package com.example.cyfarmsched.model.dto;

import java.util.List;

public record AffectedTaskItem(
    Long taskId,
    String taskNo,
    String taskType,
    String field,
    String status,
    String plannedStart,
    String plannedEnd,
    String currentMachineCode,
    Long currentDriverId,
    String currentDriverName,
    String suggestedMachineCode,
    Long suggestedDriverId,
    String suggestedDriverName,
    boolean resolvable,
    String unresolvableReason
) {}
