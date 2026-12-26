package com.wdenberg.task.dto;

import com.wdenberg.task.domain.model.Subtask;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

public record SubtaskResponse(
        UUID id,
        String title,
        boolean completed,
        Instant createdAt
) {
    public static SubtaskResponse fromEntity(Subtask subtask) {
        return new SubtaskResponse(
                subtask.getId(),
                subtask.getTitle(),
                subtask.isCompleted(),
                subtask.getCreatedAt() == null ? null : subtask.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant()
        );
    }
}