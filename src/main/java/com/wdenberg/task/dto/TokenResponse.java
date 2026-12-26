package com.wdenberg.task.dto;

import java.util.UUID;

public record TokenResponse(String accessToken, String tokenType, UUID sessionId) {}
