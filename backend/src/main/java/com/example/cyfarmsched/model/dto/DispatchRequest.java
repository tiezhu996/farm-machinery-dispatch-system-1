package com.example.cyfarmsched.model.dto;

public record DispatchRequest(String machineCode, Long driverId, String idempotencyKey) {
}
