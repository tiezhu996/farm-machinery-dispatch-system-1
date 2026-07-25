package com.example.cyfarmsched.model;

public record TaskRequest(
        String type,
        String field,
        double areaMu,
        double estimatedHours,
        String priority,
        String plannedStart,
        String plannedEnd,
        String idempotencyKey) {
}
