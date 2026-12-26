package com.wdenberg.task.infra.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
public class CookieService {
    @Value("${api.security.cookie.refresh-token-name:REFRESH_TOKEN}")
    private String name;
    @Value("${api.security.cookie.domain:}")
    private String domain;
    @Value("${api.security.cookie.secure:true}")
    private boolean secure;
    @Value("${api.security.cookie.same-site:Strict}")
    private String sameSite;

    public void write(HttpServletResponse response, String value, long seconds) {
        var cookie = ResponseCookie.from(name, value).path("/api/v1/auth")
                .httpOnly(true).secure(secure).sameSite(sameSite).maxAge(seconds);
        if (!domain.isBlank()) cookie.domain(domain);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
    }

    public String read(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (var cookie : request.getCookies()) {
                if (name.equals(cookie.getName())) return cookie.getValue();
            }
        }
        return null;
    }
}
