package com.wdenberg.task.infra.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CookieService {

    @Value("${api.security.cookie.access-token-name:ACCESS_TOKEN}")
    private String accessTokenCookieName;

    @Value("${api.security.cookie.refresh-token-name:REFRESH_TOKEN}")
    private String refreshTokenCookieName;

    @Value("${api.security.cookie.path:/}")
    private String cookiePath;

    @Value("${api.security.cookie.domain:}")
    private String cookieDomain;

    @Value("${api.security.cookie.secure:true}")
    private boolean cookieSecure;

    @Value("${api.security.cookie.same-site:Lax}")
    private String cookieSameSite;

    // =========================================================================
    // SET COOKIES (login / refresh)
    // =========================================================================

    public void setAccessTokenCookie(HttpServletResponse response, String token, int maxAgeSeconds) {
        ResponseCookie cookie = buildCookie(accessTokenCookieName, token, maxAgeSeconds);
        response.addHeader("Set-Cookie", cookie.toString());
    }

    public void setRefreshTokenCookie(HttpServletResponse response, String token, int maxAgeSeconds) {
        ResponseCookie cookie = buildCookie(refreshTokenCookieName, token, maxAgeSeconds);
        response.addHeader("Set-Cookie", cookie.toString());
    }

    private ResponseCookie buildCookie(String name, String value, int maxAgeSeconds) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path(cookiePath)
                .sameSite(cookieSameSite)
                .maxAge(Duration.ofSeconds(maxAgeSeconds));

        if (cookieDomain != null && !cookieDomain.isBlank()) {
            builder.domain(cookieDomain);
        }

        return builder.build();
    }

    // =========================================================================
    // CLEAR COOKIES (logout / refresh inválido)
    // =========================================================================

    public void clearAccessTokenCookie(HttpServletResponse response) {
        clearCookie(response, accessTokenCookieName);
    }

    public void clearRefreshTokenCookie(HttpServletResponse response) {
        clearCookie(response, refreshTokenCookieName);
    }

    private void clearCookie(HttpServletResponse response, String cookieName) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path(cookiePath)
                .sameSite(cookieSameSite)
                .maxAge(0)
                .build();
        response.addHeader("Set-Cookie", cookie.toString());
    }

    // =========================================================================
    // READ COOKIES (SecurityFilter / refresh endpoint)
    // =========================================================================

    public String getCookieValue(HttpServletRequest request, String cookieName) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public String getAccessTokenFromCookie(HttpServletRequest request) {
        return getCookieValue(request, accessTokenCookieName);
    }

    public String getRefreshTokenFromCookie(HttpServletRequest request) {
        return getCookieValue(request, refreshTokenCookieName);
    }
}
