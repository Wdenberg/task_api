package com.wdenberg.task.service;

import com.wdenberg.task.domain.model.RefreshToken;
import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.RefreshTokenRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import com.wdenberg.task.infra.security.TokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;


@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final TokenService tokenService;

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public TokenService.Tokens create(User user, String agent, String ip, String device) {
        var session = RefreshToken.builder().user(user).userAgent(agent).ipAddress(ip)
                .deviceName(device).jti(UUID.randomUUID().toString()).build();
        var tokens = renew(session);
        refreshTokenRepository.save(session);
        return tokens;
    }

    private TokenService.Tokens renew(RefreshToken session) {
        var tokens = tokenService.issue(session.getUser().getId(), session.getJti());
        session.setToken(hash(tokens.refresh()));
        session.setExpiryDate(LocalDateTime.now().plus(TokenService.REFRESH));
        return tokens;
    }

    // O bloqueio da linha permanece até o commit da troca do hash.
    @Transactional
    public Optional<TokenService.Tokens> rotate(String token) {
        return tokenService.verify(token, "refresh")
                .flatMap(jwt -> refreshTokenRepository.findByToken(hash(token))
                        .filter(RefreshToken::isValid)
                        .filter(row -> row.getJti().equals(jwt.id())
                                && row.getUser().getId().equals(jwt.userId())))
                .map(this::renew);
    }

    @Transactional
    public void logout(String access, String refresh) {
        tokenService.verify(access, "access")
                .flatMap(jwt -> refreshTokenRepository.findByJtiAndUserId(jwt.id(), jwt.userId()))
                .or(() -> tokenService.verify(refresh, "refresh")
                        .flatMap(jwt -> refreshTokenRepository.findByToken(hash(refresh))))
                .ifPresent(row -> row.setRevoked(true));
    }

    /**
     * Revoga todos os refresh tokens de um usuário (logout em todos os dispositivos).
     */
    @Transactional
    public void revokeAllRefreshTokensForUser(UUID userId) {
        refreshTokenRepository.deleteByUserId(userId);
    }

    /**
     * Lista todos os refresh tokens (ativos e revogados) de um usuário,
     * útil para exibir dispositivos/sessões ativas.
     */
    public List<RefreshToken> listRefreshTokensByUser(UUID userId) {
        return refreshTokenRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * Revoga um refresh token específico pelo ID (logout de um dispositivo específico).
     * Retorna true se encontrou e revogou, false caso contrário.
     */
    @Transactional
    public boolean revokeRefreshTokenById(UUID refreshTokenId, UUID userId) {
        return refreshTokenRepository.findById(refreshTokenId)
                .filter(rt -> rt.getUser().getId().equals(userId))
                .map(rt -> {
                    rt.setRevoked(true);
                    refreshTokenRepository.save(rt);
                    return true;
                })
                .orElse(false);
    }

}
