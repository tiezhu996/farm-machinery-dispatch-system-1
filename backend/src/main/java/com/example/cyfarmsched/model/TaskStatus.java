package com.example.cyfarmsched.model;

import com.example.cyfarmsched.constants.AppConstants;

public enum TaskStatus {
    PENDING(AppConstants.TASK_PENDING),
    DISPATCHED(AppConstants.TASK_DISPATCHED),
    WORKING(AppConstants.TASK_WORKING),
    COMPLETED(AppConstants.TASK_COMPLETED),
    CANCELLED(AppConstants.TASK_CANCELLED);

    private final String label;

    TaskStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }

    public boolean isActive() {
        return this == DISPATCHED || this == WORKING;
    }

    public static TaskStatus fromLabel(String label) {
        for (TaskStatus s : values()) {
            if (s.label.equals(label)) {
                return s;
            }
        }
        throw new IllegalArgumentException("未知任务状态: " + label);
    }
}
