package com.wdenberg.task.infra.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.wdenberg.task.exception.TooManyLoginAttemptsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Limita falhas de login por e-mail e IP e, com teto maior, por conta.
 * Os contadores ficam em memória: valem para uma instância e zeram quando ela reinicia.
 */
@Component
public class LoginAttemptLimiter {
    private static final int MAX_EMAIL_LENGTH = 150;

    private record Attempts(int count, Instant resetAt) {}

    private final int maxPerClient;
    private final int maxPerAccount;
    private final Duration window;
    private final Clock clock;
    private final Cache<String, Attempts> attempts;

    @Autowired
    public LoginAttemptLimiter(@Value("${api.security.login.max-attempts:5}") int maxPerClient,
                               @Value("${api.security.login.max-attempts-per-account:50}") int maxPerAccount,
                               @Value("${api.security.login.window:15m}") Duration window) {
        this(maxPerClient, maxPerAccount, window, Clock.systemUTC());
    }

    LoginAttemptLimiter(int maxPerClient, int maxPerAccount, Duration window, Clock clock) {
        if (maxPerClient < 1 || maxPerAccount < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("Os limites de login devem ser positivos");
        }
        this.maxPerClient = maxPerClient;
        this.maxPerAccount = maxPerAccount;
        this.window = window;
        this.clock = clock;
        // O teto impede que e-mails aleatórios consumam toda a memória.
        attempts = Caffeine.newBuilder().maximumSize(100_000).expireAfterWrite(window).build();
    }

    public <T> T attempt(String email, String ip, Supplier<T> login) {
        String account = "conta:" + normalize(email);
        String client = "cliente:" + ip + ":" + normalize(email);
        // Conte antes de verificar a senha, para requisições simultâneas não passarem do limite.
        reserve(client, maxPerClient);
        try {
            reserve(account, maxPerAccount);
        } catch (TooManyLoginAttemptsException blocked) {
            release(client);
            throw blocked;
        }
        try {
            T result = login.get();
            attempts.invalidate(client);
            attempts.invalidate(account);
            return result;
        } catch (BadCredentialsException wrongPassword) {
            throw wrongPassword;
        } catch (RuntimeException | Error failure) {
            // Uma falha interna não é culpa de quem tenta entrar.
            release(client);
            release(account);
            throw failure;
        }
    }

    private void reserve(String key, int limit) {
        Instant now = clock.instant();
        // Lançar dentro do compute mantém o registro, e o bloqueio não é prorrogado.
        attempts.asMap().compute(key, (k, current) -> {
            if (current == null || !now.isBefore(current.resetAt())) return new Attempts(1, now.plus(window));
            if (current.count() >= limit) {
                throw new TooManyLoginAttemptsException(Duration.between(now, current.resetAt()));
            }
            return new Attempts(current.count() + 1, now.plus(window));
        });
    }

    private void release(String key) {
        attempts.asMap().computeIfPresent(key, (k, current) ->
                current.count() <= 1 ? null : new Attempts(current.count() - 1, current.resetAt()));
    }

    private static String normalize(String email) {
        if (email == null) return "";
        String value = email.strip().toLowerCase(Locale.ROOT);
        return value.length() <= MAX_EMAIL_LENGTH ? value : value.substring(0, MAX_EMAIL_LENGTH);
    }
}
