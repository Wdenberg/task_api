package com.wdenberg.task.service;

import com.wdenberg.task.domain.model.RefreshToken;
import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.RefreshTokenRepository;
import com.wdenberg.task.dto.TokenResponse;
import com.wdenberg.task.infra.security.TokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RefreshTokenService {
    private static final Duration SESSION_LIFETIME = Duration.ofDays(7);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final RefreshTokenRepository sessions;
    private final TokenService accessTokens;

    public record Issued(TokenResponse access, String refresh, Instant deadline) {}

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public Issued create(User user, String agent, String ip, String device) {
        var session = RefreshToken.builder().user(user).userAgent(agent).ipAddress(ip)
                .deviceName(device).expiryDate(Instant.now().plus(SESSION_LIFETIME)).build();
        return issue(session);
    }

    private Issued issue(RefreshToken session) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        session.setCurrentDigest(digest(refresh));
        sessions.saveAndFlush(session);
        sessions.remember(session.getCurrentDigest(), session.getId());
        String access = accessTokens.issue(session.getUser().getId(), session.getId(),
                Instant.now(), session.getExpiryDate());
        return new Issued(new TokenResponse(access, "Bearer", session.getId()), refresh, session.getExpiryDate());
    }

    @Transactional
    public Optional<Issued> rotate(String refresh) {
        if (refresh == null || refresh.length() != 43) return Optional.empty();
        String hash = digest(refresh);
        var found = sessions.lockByDigest(hash).filter(RefreshToken::isValid);
        if (found.isEmpty()) return Optional.empty();

        var session = found.get();
        if (!session.getCurrentDigest().equals(hash)) {
            // Commit da revogação antes de o controller devolver 401.
            session.setRevoked(true);
            log.warn("Reuso de refresh detectado na sessão {}", session.getId());
            return Optional.empty();
        }
        return Optional.of(issue(session));
    }

    @Transactional
    public boolean logout(String refresh, TokenService.Session bearer) {
        boolean hasCookie = refresh != null && refresh.length() == 43;
        if (bearer != null) {
            revokeRefreshTokenById(bearer.id(), bearer.userId());
            // Só limpe um cookie compartilhado entre abas se ele corresponder ao Bearer.
            return !hasCookie || sessions.belongsTo(digest(refresh), bearer.id());
        }
        if (hasCookie) sessions.lockByDigest(digest(refresh)).ifPresent(row -> row.setRevoked(true));
        return true;
    }

    @Transactional
    public void revokeAllRefreshTokensForUser(UUID userId) {
        sessions.deleteByUserId(userId);
    }

    public List<RefreshToken> listRefreshTokensByUser(UUID userId) {
        return sessions.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public boolean revokeRefreshTokenById(UUID id, UUID userId) {
        return sessions.findByIdAndUserId(id, userId).map(row -> {
            row.setRevoked(true);
            return true;
        }).orElse(false);
    }
}
