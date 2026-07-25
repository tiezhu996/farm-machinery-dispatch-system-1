package com.example.cyfarmsched.model;

public record DispatchLog(
        String id,
        String taskId,
        String action,
        String fromStatus,
        String toStatus,
        String machineCode,
        String driverName,
        String windowStart,
        String windowEnd,
        String detail,
        String createdAt) {
}
