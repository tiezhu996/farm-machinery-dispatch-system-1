package com.example.cyfarmsched.model.dto;

public record AvailableDriver(
        Long id,
        String name,
        String phone,
        String shift,
        String restDay,
        double rating,
        double monthAreaMu,
        String status,
        String reason,
        double score) {
}
