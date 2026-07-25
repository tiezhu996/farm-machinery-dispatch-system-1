package com.example.cyfarmsched.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class TimeWindowTest {

    private TimeWindow w(int sh, int sm, int eh, int em) {
        LocalDateTime base = LocalDateTime.of(2026, 7, 24, 0, 0);
        return new TimeWindow(base.withHour(sh).withMinute(sm), base.withHour(eh).withMinute(em));
    }

    @Test
    void rejectsInvalidWindow() {
        assertThrows(NullPointerException.class, () -> new TimeWindow(null, LocalDateTime.now()));
        assertThrows(IllegalArgumentException.class, () -> w(10, 0, 10, 0));
        assertThrows(IllegalArgumentException.class, () -> w(10, 0, 9, 0));
    }

    @Test
    void identicalWindowsOverlap() {
        assertTrue(w(8, 0, 12, 0).overlaps(w(8, 0, 12, 0)));
    }

    @Test
    void containedWindowOverlaps() {
        assertTrue(w(8, 0, 18, 0).overlaps(w(10, 0, 12, 0)));
        assertTrue(w(10, 0, 12, 0).overlaps(w(8, 0, 18, 0)));
    }

    @Test
    void partialOverlap() {
        assertTrue(w(8, 0, 12, 0).overlaps(w(11, 0, 14, 0)));
        assertTrue(w(11, 0, 14, 0).overlaps(w(8, 0, 12, 0)));
    }

    @Test
    void adjacentWindowsDoNotOverlap() {
        // half-open: [8,12) and [12,18) touch at 12 but do not overlap
        assertFalse(w(8, 0, 12, 0).overlaps(w(12, 0, 18, 0)));
        assertFalse(w(12, 0, 18, 0).overlaps(w(8, 0, 12, 0)));
    }

    @Test
    void distantWindowsDoNotOverlap() {
        assertFalse(w(8, 0, 10, 0).overlaps(w(14, 0, 16, 0)));
    }

    @Test
    void sameStartDifferentEnd() {
        assertTrue(w(8, 0, 10, 0).overlaps(w(8, 0, 12, 0)));
    }

    @Test
    void oneMinuteOverlapBoundary() {
        // [8:00,9:00) and [8:59,10:00) overlap by one minute
        assertTrue(w(8, 0, 9, 0).overlaps(w(8, 59, 10, 0)));
        // [8:00,9:00) and [9:00,10:00) do not overlap
        assertFalse(w(8, 0, 9, 0).overlaps(w(9, 0, 10, 0)));
    }

    @Test
    void nullWindowNeverOverlaps() {
        assertFalse(w(8, 0, 12, 0).overlaps(null));
    }

    @Test
    void containsPoint() {
        TimeWindow window = w(8, 0, 12, 0);
        LocalDateTime base = LocalDateTime.of(2026, 7, 24, 0, 0);
        assertTrue(window.contains(base.withHour(8).withMinute(0)));
        assertTrue(window.contains(base.withHour(10).withMinute(0)));
        assertFalse(window.contains(base.withHour(12).withMinute(0)));
        assertFalse(window.contains(base.withHour(7).withMinute(59)));
    }
}
