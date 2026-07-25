package com.example.cyfarmsched.model.dto;

import java.time.LocalDateTime;
import java.util.List;

public record RecommendResult(
        LocalDateTime start,
        LocalDateTime end,
        String taskType,
        List<AvailableMachine> machines,
        List<AvailableDriver> drivers) {
}
