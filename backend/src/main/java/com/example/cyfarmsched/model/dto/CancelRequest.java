package com.example.cyfarmsched.model.dto;

public record CancelRequest(String reason, String idempotencyKey) {
}
