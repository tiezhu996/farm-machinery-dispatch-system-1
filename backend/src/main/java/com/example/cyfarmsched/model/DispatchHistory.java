package com.example.cyfarmsched.model;

public record DispatchHistory(
        Long id,
        Long taskId,
        String action,
        String fromStatus,
        String toStatus,
        String machineCode,
        String driverName,
        String operator,
        String remark,
        String idempotencyKey,
        String createdAt) {
}
