package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.RefreshToken;
import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.domain.repository.UserRepository;
import com.wdenberg.task.dto.DeviceSessionResponse;
import com.wdenberg.task.dto.RevokeDeviceRequest;
import com.wdenberg.task.service.RefreshTokenService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/auth/devices")
@RequiredArgsConstructor
@Tag(name = "Dispositivos", description = "Endpoints para gerenciar sessões e dispositivos do usuário autenticado")
public class DeviceController {

    private final RefreshTokenService refreshTokenService;
    private final UserRepository userRepository;

    @GetMapping
    public ResponseEntity<List<DeviceSessionResponse>> listDevices(
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        if (userDetails == null) {
            return ResponseEntity.status(401).build();
        }

        UserDetails found = userRepository.findByEmail(userDetails.getUsername());
        if (!(found instanceof User user)) {
            return ResponseEntity.status(401).build();
        }

        List<RefreshToken> tokens = refreshTokenService.listRefreshTokensByUser(user.getId());

        List<DeviceSessionResponse> devices = tokens.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());

        return ResponseEntity.ok(devices);
    }

    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Void> revokeDevice(
            @PathVariable UUID deviceId,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        if (userDetails == null) {
            return ResponseEntity.status(401).build();
        }

        UserDetails found = userRepository.findByEmail(userDetails.getUsername());
        if (!(found instanceof User user)) {
            return ResponseEntity.status(401).build();
        }

        boolean revoked = refreshTokenService.revokeRefreshTokenById(deviceId, user.getId());
        if (!revoked) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> revokeAllDevices(
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        if (userDetails == null) {
            return ResponseEntity.status(401).build();
        }

        UserDetails found = userRepository.findByEmail(userDetails.getUsername());
        if (!(found instanceof User user)) {
            return ResponseEntity.status(401).build();
        }

        refreshTokenService.revokeAllRefreshTokensForUser(user.getId());

        return ResponseEntity.noContent().build();
    }

    private DeviceSessionResponse toResponse(RefreshToken token) {
        boolean expired = token.isExpired();
        boolean active = token.isValid();

        return new DeviceSessionResponse(
                token.getId(),
                token.getDeviceName(),
                token.getUserAgent(),
                token.getIpAddress(),
                token.getCreatedAt(),
                token.getExpiryDate(),
                token.isRevoked(),
                expired,
                active
        );
    }
}
