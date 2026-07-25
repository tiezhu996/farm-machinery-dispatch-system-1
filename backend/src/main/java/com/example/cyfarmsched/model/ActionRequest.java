package com.example.cyfarmsched.model;

public record ActionRequest(
        String idempotencyKey,
        String remark) {
}
