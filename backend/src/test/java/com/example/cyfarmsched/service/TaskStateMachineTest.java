package com.example.cyfarmsched.service;

import com.example.cyfarmsched.model.TaskStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TaskStateMachineTest {

    private TaskStateMachine sm;

    @BeforeEach
    void setUp() {
        sm = new TaskStateMachine();
    }

    @Test
    void pendingCanDispatchOrCancel() {
        assertTrue(sm.canTransition(TaskStatus.PENDING, TaskStatus.DISPATCHED));
        assertTrue(sm.canTransition(TaskStatus.PENDING, TaskStatus.CANCELLED));
        assertFalse(sm.canTransition(TaskStatus.PENDING, TaskStatus.WORKING));
        assertFalse(sm.canTransition(TaskStatus.PENDING, TaskStatus.COMPLETED));
    }

    @Test
    void dispatchedCanStartOrCancel() {
        assertTrue(sm.canTransition(TaskStatus.DISPATCHED, TaskStatus.WORKING));
        assertTrue(sm.canTransition(TaskStatus.DISPATCHED, TaskStatus.CANCELLED));
        assertFalse(sm.canTransition(TaskStatus.DISPATCHED, TaskStatus.COMPLETED));
        assertFalse(sm.canTransition(TaskStatus.DISPATCHED, TaskStatus.PENDING));
    }

    @Test
    void workingCanCompleteOrCancel() {
        assertTrue(sm.canTransition(TaskStatus.WORKING, TaskStatus.COMPLETED));
        assertTrue(sm.canTransition(TaskStatus.WORKING, TaskStatus.CANCELLED));
        assertFalse(sm.canTransition(TaskStatus.WORKING, TaskStatus.DISPATCHED));
    }

    @Test
    void terminalStatesHaveNoTransitions() {
        assertTrue(sm.allowedNext(TaskStatus.COMPLETED).isEmpty());
        assertTrue(sm.allowedNext(TaskStatus.CANCELLED).isEmpty());
    }

    @Test
    void assertTransitionThrowsOnIllegal() {
        assertThrows(IllegalStateException.class,
                () -> sm.assertTransition(TaskStatus.COMPLETED, TaskStatus.WORKING));
        assertThrows(IllegalStateException.class,
                () -> sm.assertTransition(TaskStatus.PENDING, TaskStatus.COMPLETED));
    }

    @Test
    void nullFromCannotTransition() {
        assertFalse(sm.canTransition(null, TaskStatus.DISPATCHED));
        assertTrue(sm.allowedNext(null).isEmpty());
    }

    @Test
    void fullHappyPath() {
        assertDoesNotThrow(() -> sm.assertTransition(TaskStatus.PENDING, TaskStatus.DISPATCHED));
        assertDoesNotThrow(() -> sm.assertTransition(TaskStatus.DISPATCHED, TaskStatus.WORKING));
        assertDoesNotThrow(() -> sm.assertTransition(TaskStatus.WORKING, TaskStatus.COMPLETED));
    }
}
