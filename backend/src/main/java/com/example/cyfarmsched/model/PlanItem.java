package com.example.cyfarmsched.model;

/** 方案条目：一条待批量派单的任务及其推荐/调整结果与预演结论。 */
public record PlanItem(
        String id,
        String planId,
        String taskId,
        String taskType,
        String field,
        String machineCode,
        String driverName,
        double estimatedHours,
        String windowStart,
        String windowEnd,
        String previewStatus,
        String conflictReason) {
}
