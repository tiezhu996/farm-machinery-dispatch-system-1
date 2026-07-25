package com.example.cyfarmsched.model.dto;

public record ReassignRequest(String machineCode, Long driverId, String reason, String idempotencyKey) {
}
