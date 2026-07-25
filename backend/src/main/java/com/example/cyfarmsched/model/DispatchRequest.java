package com.example.cyfarmsched.model;

public record DispatchRequest(
        String machineCode,
        String driverName,
        String plannedStart,
        String plannedEnd,
        String idempotencyKey,
        String remark) {
}
