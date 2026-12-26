package com.wdenberg.task.dto;

import java.time.Instant;
import java.util.UUID;

public record DeviceSessionResponse(
        UUID id,
        String deviceName,
        String userAgent,
        String ipAddress,
        Instant createdAt,
        Instant expiryDate,
        boolean revoked,
        boolean expired,
        boolean active
) {
}
