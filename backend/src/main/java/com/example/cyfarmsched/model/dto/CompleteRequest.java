package com.example.cyfarmsched.model.dto;

public record CompleteRequest(Double actualHours, Double actualAreaMu, String idempotencyKey) {
}
