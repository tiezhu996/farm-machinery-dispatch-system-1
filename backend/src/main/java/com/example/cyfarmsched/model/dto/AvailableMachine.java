package com.example.cyfarmsched.model.dto;

public record AvailableMachine(
        String code,
        String name,
        String model,
        int horsepower,
        double workHours,
        String status,
        String reason,
        double score) {
}
