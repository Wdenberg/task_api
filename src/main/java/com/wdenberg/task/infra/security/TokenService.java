package com.wdenberg.task.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class TokenService {
    private static final String ISSUER = "todo-list-api";
    public static final Duration ACCESS = Duration.ofMinutes(15);
    public static final Duration REFRESH = Duration.ofDays(7);
    private final Algorithm algorithm;

    public TokenService(@Value("${api.security.token.secret}") String secret) {
        if (secret.isBlank()) throw new IllegalArgumentException("JWT_SECRET obrigatório");
        algorithm = Algorithm.HMAC256(secret);
    }

    public record Session(UUID userId, String id) {}
    public record Tokens(String access, String refresh) {}

    public Tokens issue(UUID userId, String sessionId) {
        return new Tokens(sign(userId, sessionId, "access", ACCESS),
                sign(userId, sessionId, "refresh", REFRESH));
    }

    private String sign(UUID userId, String sessionId, String type, Duration lifetime) {
        Instant now = Instant.now();
        return JWT.create().withIssuer(ISSUER).withSubject(userId.toString())
                .withJWTId(UUID.randomUUID().toString())
                .withClaim("sid", sessionId).withClaim("token_type", type)
                .withIssuedAt(now).withExpiresAt(now.plus(lifetime)).sign(algorithm);
    }

    public Optional<Session> verify(String token, String type) {
        if (token == null || token.isBlank()) return Optional.empty();
        try {
            var jwt = JWT.require(algorithm).withIssuer(ISSUER).withClaim("token_type", type)
                    .withClaimPresence("exp").withClaimPresence("sub").withClaimPresence("sid")
                    .build().verify(token);
            return Optional.of(new Session(UUID.fromString(jwt.getSubject()), jwt.getClaim("sid").asString()));
        } catch (JWTVerificationException | IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
