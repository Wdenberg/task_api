package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.dto.AuthenticationRequest;
import com.wdenberg.task.dto.RegisterRequest;
import com.wdenberg.task.dto.TokenResponse;
import com.wdenberg.task.infra.security.CookieService;
import com.wdenberg.task.infra.security.LoginAttemptLimiter;
import com.wdenberg.task.infra.security.TokenService;
import org.springframework.security.core.Authentication;
import com.wdenberg.task.service.AuthService;
import com.wdenberg.task.service.RefreshTokenService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticação", description = "Login, renovação e revogação de sessões")
public class AuthController {
    private final AuthService auth;
    private final RefreshTokenService sessions;
    private final CookieService cookies;
    private final LoginAttemptLimiter limiter;

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@RequestBody @Valid AuthenticationRequest request,
            HttpServletRequest http, HttpServletResponse response) {
        String ip = limit(http.getRemoteAddr(), 45);
        var tokens = limiter.attempt(request.email(), ip, () -> auth.login(request,
                limit(http.getHeader("User-Agent"), 500), ip, limit(http.getHeader("X-Device-Name"), 200)));
        return issued(tokens, response);
    }

    private String limit(String value, int length) {
        return value == null || value.length() <= length ? value : value.substring(0, length);
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        var tokens = sessions.rotate(cookies.read(request))
                .orElseThrow(() -> new BadCredentialsException("Sessão inválida"));
        return issued(tokens, response);
    }

    private ResponseEntity<TokenResponse> issued(RefreshTokenService.Issued tokens, HttpServletResponse response) {
        long remaining = tokens.deadline().getEpochSecond() - Instant.now().getEpochSecond();
        cookies.write(response, tokens.refresh(), Math.max(0, remaining));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tokens.access());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication auth, HttpServletRequest request, HttpServletResponse response) {
        var bearer = auth != null && auth.getDetails() instanceof TokenService.Session session ? session : null;
        if (sessions.logout(cookies.read(request), bearer)) return clear(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal User user, HttpServletResponse response) {
        sessions.revokeAllRefreshTokensForUser(user.getId());
        return clear(response);
    }

    private ResponseEntity<Void> clear(HttpServletResponse response) {
        cookies.write(response, "", 0);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/register")
    public ResponseEntity<Void> register(@RequestBody @Valid RegisterRequest request) {
        return auth.register(request) ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
    }
}
