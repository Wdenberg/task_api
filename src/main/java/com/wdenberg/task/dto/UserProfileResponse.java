package com.wdenberg.task.dto;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String name,
        String email,
        Instant createdAt,
        String photoUrl
) {
}
