package com.wdenberg.task.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class TokenService {
    private static final String ISSUER = "todo-list-api";
    private static final String AUDIENCE = "task-api";
    public static final Duration ACCESS = Duration.ofMinutes(15);
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    public TokenService(@Value("${api.security.token.secret}") String secret) {
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || key.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET deve conter ao menos 32 bytes");
        }
        algorithm = Algorithm.HMAC256(key);
        verifier = JWT.require(algorithm).withIssuer(ISSUER).withAudience(AUDIENCE)
                .withClaim("token_type", "access").withClaimPresence("exp")
                .withClaimPresence("sub").withClaimPresence("sid").build();
    }

    public record Session(UUID userId, UUID id) {}

    public String issue(UUID userId, UUID sessionId, Instant now, Instant deadline) {
        Instant expiry = now.plus(ACCESS);
        if (deadline.isBefore(expiry)) expiry = deadline;
        return JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject(userId.toString())
                .withJWTId(UUID.randomUUID().toString()).withClaim("sid", sessionId.toString())
                .withClaim("token_type", "access").withIssuedAt(now).withExpiresAt(expiry).sign(algorithm);
    }

    public Optional<Session> verify(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        try {
            var jwt = verifier.verify(token);
            return Optional.of(new Session(UUID.fromString(jwt.getSubject()),
                    UUID.fromString(jwt.getClaim("sid").asString())));
        } catch (JWTVerificationException | IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
