package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.UserRepository;
import com.wdenberg.task.dto.AuthenticationRequest;
import org.springframework.security.web.csrf.CsrfToken;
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

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticação", description = "Endpoints para Login, registro, refresh e logout de Usuários (JWT em Cookie HttpOnly)")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final UserRepository userRepository;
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

        setCookies(response, refreshTokenService.create(user, userAgent, ipAddress, deviceName));
        return ResponseEntity.ok().build();
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    private void setCookies(HttpServletResponse response, TokenService.Tokens tokens) {
        cookieService.setAccessTokenCookie(response, tokens.access(), (int) TokenService.ACCESS.toSeconds());
        cookieService.setRefreshTokenCookie(response, tokens.refresh(), (int) TokenService.REFRESH.toSeconds());
    }

    @PostMapping("/refresh")
    public ResponseEntity<Void> refresh(HttpServletRequest request, HttpServletResponse response) {
        var tokens = refreshTokenService.rotate(cookieService.getRefreshTokenFromCookie(request));
        if (tokens.isEmpty()) return ResponseEntity.status(401).build();
        setCookies(response, tokens.get());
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
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        refreshTokenService.logout(cookieService.getAccessTokenFromCookie(request),
                cookieService.getRefreshTokenFromCookie(request));
        return clearCookies(response);
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal User user, HttpServletResponse response) {
        refreshTokenService.revokeAllRefreshTokensForUser(user.getId());
        return clearCookies(response);
    }

    private ResponseEntity<Void> clearCookies(HttpServletResponse response) {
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
