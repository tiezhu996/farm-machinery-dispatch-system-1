package com.example.cyfarmsched.service;

import com.example.cyfarmsched.model.TaskStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Component
public class TaskStateMachine {

    private static final Map<TaskStatus, Set<TaskStatus>> TRANSITIONS = new EnumMap<>(TaskStatus.class);

    static {
        TRANSITIONS.put(TaskStatus.PENDING, EnumSet.of(TaskStatus.DISPATCHED, TaskStatus.CANCELLED));
        TRANSITIONS.put(TaskStatus.DISPATCHED, EnumSet.of(TaskStatus.WORKING, TaskStatus.CANCELLED));
        TRANSITIONS.put(TaskStatus.WORKING, EnumSet.of(TaskStatus.COMPLETED, TaskStatus.CANCELLED));
        TRANSITIONS.put(TaskStatus.COMPLETED, EnumSet.noneOf(TaskStatus.class));
        TRANSITIONS.put(TaskStatus.CANCELLED, EnumSet.noneOf(TaskStatus.class));
    }

    public boolean canTransition(TaskStatus from, TaskStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return TRANSITIONS.getOrDefault(from, EnumSet.noneOf(TaskStatus.class)).contains(to);
    }

    public Set<TaskStatus> allowedNext(TaskStatus from) {
        if (from == null) {
            return EnumSet.noneOf(TaskStatus.class);
        }
        return EnumSet.copyOf(TRANSITIONS.getOrDefault(from, EnumSet.noneOf(TaskStatus.class)));
    }

    public void assertTransition(TaskStatus from, TaskStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateException(
                    "非法状态流转: " + (from == null ? "null" : from.label()) + " -> " + (to == null ? "null" : to.label()));
        }
    }
}
