package com.wdenberg.task.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.wdenberg.task.domain.model.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class TokenService {

    private static final String ISSUER = "todo-list-api";

    // Access token: curto (15 minutos) — usado em cada requisição via header Authorization
    private static final Duration ACCESS_TOKEN_EXPIRATION = Duration.ofMinutes(15);

    // Refresh token: longo (7 dias) — usado apenas para renovar o access token
    private static final Duration REFRESH_TOKEN_EXPIRATION = Duration.ofDays(7);

    private final String secret;

    public TokenService(
            @Value("${api.security.token.secret}") String secret
    ) {
        this.secret = secret;
    }

    // =========================================================================
    // ACCESS TOKEN
    // =========================================================================

    public String generateAccessToken(User user) {
        try {
            Algorithm algorithm = getAlgorithm();
            String jti = UUID.randomUUID().toString();
            Instant now = Instant.now();

            return JWT.create()
                    .withIssuer(ISSUER)
                    .withSubject(user.getEmail())
                    .withClaim("jti", jti)
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(ACCESS_TOKEN_EXPIRATION))
                    .sign(algorithm);

        } catch (JWTCreationException exception) {
            throw new RuntimeException("Erro ao gerar access token JWT", exception);
        }
    }

    // =========================================================================
    // REFRESH TOKEN
    // =========================================================================

    public String generateRefreshToken(User user) {
        try {
            Algorithm algorithm = getAlgorithm();
            String jti = UUID.randomUUID().toString();
            Instant now = Instant.now();

            return JWT.create()
                    .withIssuer(ISSUER)
                    .withSubject(user.getEmail())
                    .withClaim("jti", jti)
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(REFRESH_TOKEN_EXPIRATION))
                    .sign(algorithm);

        } catch (JWTCreationException exception) {
            throw new RuntimeException("Erro ao gerar refresh token JWT", exception);
        }
    }

    // =========================================================================
    // VALIDAÇÃO E EXTRAÇÃO DE CLAIMS
    // =========================================================================

    public String validateToken(String token) {
        try {
            return JWT.require(getAlgorithm())
                    .withIssuer(ISSUER)
                    .build()
                    .verify(token)
                    .getSubject();

        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    public String getJti(String token) {
        try {
            DecodedJWT decoded = JWT.require(getAlgorithm())
                    .withIssuer(ISSUER)
                    .build()
                    .verify(token);
            return decoded.getClaim("jti").asString();

        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    public Instant getIssuedAt(String token) {
        try {
            DecodedJWT decoded = JWT.require(getAlgorithm())
                    .withIssuer(ISSUER)
                    .build()
                    .verify(token);
            return decoded.getIssuedAt() != null
                    ? decoded.getIssuedAt().toInstant()
                    : null;

        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    private Algorithm getAlgorithm() {
        return Algorithm.HMAC256(secret);
    }

    public Duration getAccessTokenExpiration() {
        return ACCESS_TOKEN_EXPIRATION;
    }

    public Duration getRefreshTokenExpiration() {
        return REFRESH_TOKEN_EXPIRATION;
    }
}
