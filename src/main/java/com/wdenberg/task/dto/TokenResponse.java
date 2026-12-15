package com.wdenberg.task.dto;

public record TokenResponse(
        String accessToken,
        String refreshToken
) {
}
