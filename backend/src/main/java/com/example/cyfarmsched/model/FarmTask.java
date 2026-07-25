package com.example.cyfarmsched.model;

import java.time.LocalDateTime;

public record FarmTask(
        Long id,
        String taskNo,
        String type,
        String field,
        double areaMu,
        double estimatedHours,
        String status,
        String priority,
        LocalDateTime plannedStartAt,
        LocalDateTime plannedEndAt,
        String assignedMachineCode,
        Long assignedDriverId,
        String assignedDriverName,
        LocalDateTime actualStartAt,
        LocalDateTime actualEndAt,
        Double actualHours,
        Double actualAreaMu,
        String notes,
        String idempotencyKey,
        int version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public TaskStatus statusEnum() {
        return TaskStatus.fromLabel(status);
    }

    public TimeWindow window() {
        if (plannedStartAt == null || plannedEndAt == null) {
            return null;
        }
        return new TimeWindow(plannedStartAt, plannedEndAt);
    }

    public FarmTask withStatus(String newStatus) {
        return new FarmTask(id, taskNo, type, field, areaMu, estimatedHours, newStatus, priority,
                plannedStartAt, plannedEndAt, assignedMachineCode, assignedDriverId, assignedDriverName,
                actualStartAt, actualEndAt, actualHours, actualAreaMu, notes, idempotencyKey, version,
                createdAt, updatedAt);
    }
}
