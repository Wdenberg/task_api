package com.wdenberg.task.service;

import com.wdenberg.task.domain.model.RefreshToken;
import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.RefreshTokenRepository;
import com.wdenberg.task.domain.repository.UserRepository;
import com.wdenberg.task.infra.security.TokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final TokenService tokenService;

    /**
     * Gera um refresh token para o usuário, salva no banco e retorna a string JWT.
     * Suporta múltiplos dispositivos (não revoga tokens anteriores por padrão).
     */
    @Transactional
    public String createRefreshToken(User user, String userAgent, String ipAddress, String deviceName) {
        String refreshTokenString = tokenService.generateRefreshToken(user);
        String jti = tokenService.getJti(refreshTokenString);

        LocalDateTime expiryDate = LocalDateTime.now()
                .plusDays(tokenService.getRefreshTokenExpiration().toDays());

        RefreshToken refreshToken = RefreshToken.builder()
                .token(refreshTokenString)
                .jti(jti)
                .user(user)
                .expiryDate(expiryDate)
                .revoked(false)
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .deviceName(deviceName)
                .build();

        refreshTokenRepository.save(refreshToken);
        return refreshTokenString;
    }

    /**
     * Valida se o refresh token existe no banco, não está revogado e não expirou.
     * Retorna o RefreshToken se válido, ou Optional.empty() caso contrário.
     */
    public Optional<RefreshToken> validateRefreshToken(String refreshToken) {
        Optional<RefreshToken> stored = refreshTokenRepository.findByToken(refreshToken);
        return stored.filter(RefreshToken::isValid);
    }

    /**
     * Revoga um refresh token específico (logout de uma sessão/dispositivo).
     */
    @Transactional
    public void revokeRefreshToken(String refreshToken) {
        refreshTokenRepository.findByToken(refreshToken)
                .ifPresent(rt -> {
                    rt.setRevoked(true);
                    refreshTokenRepository.save(rt);
                });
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

    /**
     * Extrai o jti de um refresh token JWT para buscar no banco.
     */
    public String extractJti(String refreshToken) {
        return tokenService.getJti(refreshToken);
    }
}
