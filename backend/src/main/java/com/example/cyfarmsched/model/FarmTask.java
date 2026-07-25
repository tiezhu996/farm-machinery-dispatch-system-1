package com.example.cyfarmsched.model;

public record FarmTask(
        Long id,
        String type,
        String field,
        double areaMu,
        double estimatedHours,
        String status,
        String priority,
        String machineCode,
        String driverName,
        String plannedStart,
        String plannedEnd,
        String idempotencyKey,
        String createdAt,
        String updatedAt) {
}
