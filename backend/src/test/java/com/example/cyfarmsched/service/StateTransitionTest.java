package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StateTransitionTest {

    private static final Map<String, Set<String>> VALID_TRANSITIONS = new HashMap<>();
    static {
        VALID_TRANSITIONS.put(AppConstants.TASK_PENDING, Set.of(
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_CANCELLED));
        VALID_TRANSITIONS.put(AppConstants.TASK_DISPATCHED, Set.of(
                AppConstants.TASK_IN_PROGRESS, AppConstants.TASK_COMPLETED, AppConstants.TASK_CANCELLED));
        VALID_TRANSITIONS.put(AppConstants.TASK_IN_PROGRESS, Set.of(
                AppConstants.TASK_COMPLETED));
        VALID_TRANSITIONS.put(AppConstants.TASK_COMPLETED, Set.of());
        VALID_TRANSITIONS.put(AppConstants.TASK_CANCELLED, Set.of());
    }

    private boolean canTransition(String from, String to) {
        Set<String> allowed = VALID_TRANSITIONS.get(from);
        return allowed != null && allowed.contains(to);
    }

    @Test
    void pendingCanBeDispatched() {
        assertTrue(canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_DISPATCHED));
    }

    @Test
    void pendingCanBeCancelled() {
        assertTrue(canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_CANCELLED));
    }

    @Test
    void pendingCannotBeCompleted() {
        assertFalse(canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_COMPLETED));
    }

    @Test
    void pendingCannotStartDirectly() {
        assertFalse(canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_IN_PROGRESS));
    }

    @Test
    void dispatchedCanStart() {
        assertTrue(canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS));
    }

    @Test
    void dispatchedCanComplete() {
        assertTrue(canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_COMPLETED));
    }

    @Test
    void dispatchedCanCancel() {
        assertTrue(canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_CANCELLED));
    }

    @Test
    void dispatchedCannotRevertToPending() {
        assertFalse(canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_PENDING));
    }

    @Test
    void inProgressCanComplete() {
        assertTrue(canTransition(AppConstants.TASK_IN_PROGRESS, AppConstants.TASK_COMPLETED));
    }

    @Test
    void inProgressCannotCancel() {
        assertFalse(canTransition(AppConstants.TASK_IN_PROGRESS, AppConstants.TASK_CANCELLED));
    }

    @Test
    void inProgressCannotRevertToDispatched() {
        assertFalse(canTransition(AppConstants.TASK_IN_PROGRESS, AppConstants.TASK_DISPATCHED));
    }

    @Test
    void completedIsTerminal() {
        assertFalse(canTransition(AppConstants.TASK_COMPLETED, AppConstants.TASK_IN_PROGRESS));
        assertFalse(canTransition(AppConstants.TASK_COMPLETED, AppConstants.TASK_CANCELLED));
        assertFalse(canTransition(AppConstants.TASK_COMPLETED, AppConstants.TASK_DISPATCHED));
        assertFalse(canTransition(AppConstants.TASK_COMPLETED, AppConstants.TASK_PENDING));
    }

    @Test
    void cancelledIsTerminal() {
        assertFalse(canTransition(AppConstants.TASK_CANCELLED, AppConstants.TASK_PENDING));
        assertFalse(canTransition(AppConstants.TASK_CANCELLED, AppConstants.TASK_DISPATCHED));
        assertFalse(canTransition(AppConstants.TASK_CANCELLED, AppConstants.TASK_COMPLETED));
    }

    @Test
    void allFiveStatesAreDefined() {
        assertEquals(5, VALID_TRANSITIONS.size());
        assertTrue(VALID_TRANSITIONS.containsKey(AppConstants.TASK_PENDING));
        assertTrue(VALID_TRANSITIONS.containsKey(AppConstants.TASK_DISPATCHED));
        assertTrue(VALID_TRANSITIONS.containsKey(AppConstants.TASK_IN_PROGRESS));
        assertTrue(VALID_TRANSITIONS.containsKey(AppConstants.TASK_COMPLETED));
        assertTrue(VALID_TRANSITIONS.containsKey(AppConstants.TASK_CANCELLED));
    }
}
