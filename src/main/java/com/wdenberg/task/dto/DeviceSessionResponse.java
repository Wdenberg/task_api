package com.wdenberg.task.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record DeviceSessionResponse(
        UUID id,
        String deviceName,
        String userAgent,
        String ipAddress,
        LocalDateTime createdAt,
        LocalDateTime expiryDate,
        boolean revoked,
        boolean expired,
        boolean active
) {
}
