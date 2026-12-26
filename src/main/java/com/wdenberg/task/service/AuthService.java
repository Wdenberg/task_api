package com.wdenberg.task.service;

import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.UserRepository;
import com.wdenberg.task.dto.AuthenticationRequest;
import com.wdenberg.task.dto.RegisterRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final AuthenticationManager authentication;
    private final UserRepository users;
    private final RefreshTokenService sessions;
    private final PasswordEncoder passwords;

    @Transactional
    public RefreshTokenService.Issued login(AuthenticationRequest request, String agent, String ip, String device) {
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password());
        var user = (User) authentication.authenticate(credentials).getPrincipal();
        // O BCrypt já conferiu a senha digitada. Este é o hash lido do banco, não o texto plano.
        String verifiedHash = user.getPassword();
        // Confirme sob lock que a senha verificada ainda é a atual, antes de criar a sessão.
        users.lockAuthenticatedUser(user.getId(), user.getEmail(), verifiedHash)
                .orElseThrow(() -> new BadCredentialsException("Credenciais inválidas"));
        return sessions.create(user, agent, ip, device);
    }

    @Transactional
    public boolean register(RegisterRequest request) {
        if (users.findByEmail(request.email()) != null) return false;
        users.save(User.builder().name(request.name()).email(request.email())
                .password(passwords.encode(request.password())).build());
        return true;
    }
}
