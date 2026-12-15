package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.UserRepository;
import com.wdenberg.task.dto.AuthenticationRequest;
import com.wdenberg.task.dto.LogoutRequest;
import com.wdenberg.task.dto.RegisterRequest;
import com.wdenberg.task.infra.security.CookieService;
import com.wdenberg.task.infra.security.TokenService;
import com.wdenberg.task.service.RefreshTokenService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticação", description = "Endpoints para Login, registro, refresh e logout de Usuários (JWT em Cookie HttpOnly)")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final CookieService cookieService;
    private final PasswordEncoder passwordEncoder;


    @PostMapping("/login")
    public ResponseEntity<Void> login(
            @RequestBody @Valid AuthenticationRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse response
    ) {

        var usernamePassword = new UsernamePasswordAuthenticationToken(request.email(), request.password());
        var auth = this.authenticationManager.authenticate(usernamePassword);

        User user = (User) auth.getPrincipal();

        // Captura informações do dispositivo para rastreamento de sessão
        String userAgent = httpRequest.getHeader("User-Agent");
        String ipAddress = extractIpAddress(httpRequest);
        String deviceName = httpRequest.getHeader("X-Device-Name");

        // Gera access token (curto, 15 min) e refresh token (longo, 7 dias)
        String accessToken = tokenService.generateAccessToken(user);
        String refreshToken = refreshTokenService.createRefreshToken(
                user, userAgent, ipAddress, deviceName
        );

        // Define os cookies HttpOnly + Secure + SameSite na resposta
        cookieService.setAccessTokenCookie(
                response,
                accessToken,
                (int) tokenService.getAccessTokenExpiration().getSeconds()
        );
        cookieService.setRefreshTokenCookie(
                response,
                refreshToken,
                (int) tokenService.getRefreshTokenExpiration().getSeconds()
        );

        return ResponseEntity.ok().build();
    }


    @PostMapping("/refresh")
    public ResponseEntity<Void> refresh(
            HttpServletRequest request,
            HttpServletResponse response
    ) {

        // Lê o refresh token do cookie HttpOnly
        String refreshToken = cookieService.getRefreshTokenFromCookie(request);
        if (refreshToken == null) {
            // Não há refresh token: limpa qualquer cookie residual e retorna 401
            cookieService.clearAccessTokenCookie(response);
            cookieService.clearRefreshTokenCookie(response);
            return ResponseEntity.status(401).build();
        }

        // Valida o refresh token no banco (existe, não revogado, não expirado)
        var stored = refreshTokenService.validateRefreshToken(refreshToken);
        if (stored.isEmpty()) {
            // Refresh token inválido: limpa cookies e retorna 401
            cookieService.clearAccessTokenCookie(response);
            cookieService.clearRefreshTokenCookie(response);
            return ResponseEntity.status(401).build();
        }

        User user = stored.get().getUser();

        // Captura informações do novo dispositivo para a rotação
        String userAgent = request.getHeader("User-Agent");
        String ipAddress = extractIpAddress(request);
        String deviceName = request.getHeader("X-Device-Name");

        // Refresh token rotation: revoga o usado e cria um novo com dados do dispositivo atual
        refreshTokenService.revokeRefreshToken(refreshToken);
        String newRefreshToken = refreshTokenService.createRefreshToken(
                user, userAgent, ipAddress, deviceName
        );

        // Gera um novo access token
        String newAccessToken = tokenService.generateAccessToken(user);

        // Define os novos cookies na resposta
        cookieService.setAccessTokenCookie(
                response,
                newAccessToken,
                (int) tokenService.getAccessTokenExpiration().getSeconds()
        );
        cookieService.setRefreshTokenCookie(
                response,
                newRefreshToken,
                (int) tokenService.getRefreshTokenExpiration().getSeconds()
        );

        return ResponseEntity.ok().build();
    }

    /**
     * Extrai o endereço IP do cliente considerando proxies (X-Forwarded-For).
     */
    private String extractIpAddress(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            // Pega o primeiro IP da cadeia (cliente original)
            return xForwardedFor.split(",")[0].trim();
        }
        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isEmpty()) {
            return xRealIp.trim();
        }
        return request.getRemoteAddr();
    }


    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest request,
            HttpServletResponse response,
            @AuthenticationPrincipal UserDetails userDetails
    ) {

        // Revoga o refresh token presente no cookie (se houver)
        String refreshToken = cookieService.getRefreshTokenFromCookie(request);
        if (refreshToken != null) {
            refreshTokenService.revokeRefreshToken(refreshToken);
        }

        // Se o usuário estiver autenticado, revoga todos os seus refresh tokens (logout em todos os dispositivos)
        if (userDetails != null) {
            UserDetails found = userRepository.findByEmail(userDetails.getUsername());
            if (found instanceof User user) {
                refreshTokenService.revokeAllRefreshTokensForUser(user.getId());
            }
        }

        // Limpa os cookies do cliente
        cookieService.clearAccessTokenCookie(response);
        cookieService.clearRefreshTokenCookie(response);

        return ResponseEntity.noContent().build();
    }


    @PostMapping("/register")
    public ResponseEntity<Void> register(@RequestBody @Valid RegisterRequest registerRequest) {
        if (this.userRepository.findByEmail(registerRequest.email()) != null) {
            return ResponseEntity.badRequest().build();
        }

        String encryptedPassword = passwordEncoder.encode(registerRequest.password());

        User newUser = User.builder()
                .name(registerRequest.name())
                .email(registerRequest.email())
                .password(encryptedPassword)
                .build();

        this.userRepository.save(newUser);
        return ResponseEntity.ok().build();
    }

}
