package com.example.cyfarmsched.model.dto;

import java.time.LocalDateTime;

public record RecommendRequest(LocalDateTime start, LocalDateTime end, String taskType) {
}
