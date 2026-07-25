package com.example.cyfarmsched.model.dto;

import java.util.List;

/**
 * Preview of a batch reorder: affected tasks, conflicts, and proposed alternatives.
 * Returned before confirm so the operator can review.
 */
public record BatchReorderPreview(
    String resourceType,
    String resourceIdentifier,
    int affectedCount,
    List<AffectedTaskItem> affectedTasks,
    List<String> conflicts,      // tasks that cannot be reassigned
    boolean allResolvable,       // true only if every affected task has an alternative
    List<AvailableMachine> machineAlternatives,
    List<AvailableDriver> driverAlternatives
) {}
