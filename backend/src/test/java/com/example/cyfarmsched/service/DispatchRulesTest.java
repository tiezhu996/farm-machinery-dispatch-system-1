package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** 覆盖状态流转与时间窗冲突边界。 */
class DispatchRulesTest {

    // ---------------- 状态机流转 ----------------
    @Test
    void pendingCanDispatchOrCancel() {
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_DISPATCHED));
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_CANCELLED));
    }

    @Test
    void pendingCannotJumpToWorkingOrDone() {
        assertFalse(DispatchRules.canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_WORKING));
        assertFalse(DispatchRules.canTransition(AppConstants.TASK_PENDING, AppConstants.TASK_DONE));
    }

    @Test
    void dispatchedSupportsReassignStartCancel() {
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_DISPATCHED)); // 改派
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING));
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_DISPATCHED, AppConstants.TASK_CANCELLED));
    }

    @Test
    void workingCanCompleteOrCancelOnly() {
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_WORKING, AppConstants.TASK_DONE));
        assertTrue(DispatchRules.canTransition(AppConstants.TASK_WORKING, AppConstants.TASK_CANCELLED));
        assertFalse(DispatchRules.canTransition(AppConstants.TASK_WORKING, AppConstants.TASK_DISPATCHED));
    }

    @Test
    void terminalStatesAreClosed() {
        assertFalse(DispatchRules.canTransition(AppConstants.TASK_DONE, AppConstants.TASK_WORKING));
        assertFalse(DispatchRules.canTransition(AppConstants.TASK_CANCELLED, AppConstants.TASK_DISPATCHED));
    }

    @Test
    void assertTransitionThrowsOnIllegal() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> DispatchRules.assertTransition(AppConstants.TASK_DONE, AppConstants.TASK_WORKING));
        assertEquals("ILLEGAL_TRANSITION", ex.getCode());
    }

    @Test
    void assertTransitionThrowsOnUnknownStatus() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> DispatchRules.assertTransition("未知", AppConstants.TASK_DISPATCHED));
        assertEquals("INVALID_STATUS", ex.getCode());
    }

    // ---------------- 时间窗重叠边界 ----------------
    private LocalDateTime t(String s) {
        return LocalDateTime.parse(s);
    }

    @Test
    void overlappingWindowsDetected() {
        assertTrue(DispatchRules.overlaps(
                t("2026-07-25T08:00"), t("2026-07-25T12:00"),
                t("2026-07-25T10:00"), t("2026-07-25T14:00")));
    }

    @Test
    void adjacentWindowsDoNotOverlap() {
        // 首尾相接：[08:00,12:00) 与 [12:00,16:00) 不冲突
        assertFalse(DispatchRules.overlaps(
                t("2026-07-25T08:00"), t("2026-07-25T12:00"),
                t("2026-07-25T12:00"), t("2026-07-25T16:00")));
    }

    @Test
    void separateWindowsDoNotOverlap() {
        assertFalse(DispatchRules.overlaps(
                t("2026-07-25T08:00"), t("2026-07-25T10:00"),
                t("2026-07-25T13:00"), t("2026-07-25T15:00")));
    }

    @Test
    void containedWindowOverlaps() {
        assertTrue(DispatchRules.overlaps(
                t("2026-07-25T08:00"), t("2026-07-25T18:00"),
                t("2026-07-25T10:00"), t("2026-07-25T11:00")));
    }

    // ---------------- 数量与时间窗校验 ----------------
    @Test
    void invalidWindowRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> DispatchRules.assertWindow(t("2026-07-25T12:00"), t("2026-07-25T08:00")));
        assertEquals("INVALID_WINDOW", ex.getCode());
    }

    @Test
    void nonPositiveQuantitiesRejected() {
        assertEquals("INVALID_AREA",
                assertThrows(BusinessException.class, () -> DispatchRules.assertQuantities(0, 5)).getCode());
        assertEquals("INVALID_HOURS",
                assertThrows(BusinessException.class, () -> DispatchRules.assertQuantities(10, 0)).getCode());
    }
}
