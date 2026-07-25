package com.example.cyfarmsched.model.dto;

import java.time.LocalDateTime;

public record TaskUpdateRequest(
        Long version,
        String taskType,
        String fieldName,
        Double areaMu,
        Double estimatedHours,
        String priority,
        LocalDateTime plannedStartAt,
        LocalDateTime plannedEndAt,
        String notes,
        String idempotencyKey) {
}
