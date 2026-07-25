package com.example.cyfarmsched.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class TimeWindowConflictTest {

    private boolean windowsOverlap(LocalDateTime s1, LocalDateTime e1, LocalDateTime s2, LocalDateTime e2) {
        return s1.isBefore(e2) && e1.isAfter(s2);
    }

    @Test
    void identicalWindowsOverlap() {
        LocalDateTime s = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e = LocalDateTime.of(2026, 7, 24, 18, 0);
        assertTrue(windowsOverlap(s, e, s, e));
    }

    @Test
    void containedWindowOverlaps() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 18, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 10, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 14, 0);
        assertTrue(windowsOverlap(s1, e1, s2, e2));
        assertTrue(windowsOverlap(s2, e2, s1, e1));
    }

    @Test
    void overlappingWindowsDetected() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 12, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 10, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 15, 0);
        assertTrue(windowsOverlap(s1, e1, s2, e2));
    }

    @Test
    void adjacentWindowsDoNotOverlap() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 12, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 12, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 18, 0);
        assertFalse(windowsOverlap(s1, e1, s2, e2));
        assertFalse(windowsOverlap(s2, e2, s1, e1));
    }

    @Test
    void nonOverlappingWindowsDoNotConflict() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 12, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 13, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 18, 0);
        assertFalse(windowsOverlap(s1, e1, s2, e2));
    }

    @Test
    void separateDaysDoNotOverlap() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 18, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 25, 8, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 25, 18, 0);
        assertFalse(windowsOverlap(s1, e1, s2, e2));
    }

    @Test
    void startTouchingEndIsBoundaryNoOverlap() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 18, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 18, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 22, 0);
        assertFalse(windowsOverlap(s1, e1, s2, e2));
    }

    @Test
    void zeroLengthWindowEdgeCase() {
        LocalDateTime s1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e1 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime s2 = LocalDateTime.of(2026, 7, 24, 8, 0);
        LocalDateTime e2 = LocalDateTime.of(2026, 7, 24, 12, 0);
        assertFalse(windowsOverlap(s1, e1, s2, e2));
    }
}
