package com.example.cyfarmsched.model;

import java.time.LocalDateTime;

public record TaskDispatchHistory(
        Long id,
        Long taskId,
        String action,
        String fromStatus,
        String toStatus,
        String machineCode,
        Long driverId,
        String driverName,
        String reason,
        String idempotencyKey,
        String operator,
        LocalDateTime createdAt) {
}
