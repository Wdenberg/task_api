package com.wdenberg.task.dto;

import jakarta.validation.constraints.NotBlank;

public record RevokeDeviceRequest(
        @NotBlank(message = "O ID do dispositivo é obrigatório")
        String deviceId
) {
}
