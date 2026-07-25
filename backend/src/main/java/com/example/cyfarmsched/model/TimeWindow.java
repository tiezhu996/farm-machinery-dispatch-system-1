package com.example.cyfarmsched.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record TimeWindow(LocalDateTime start, LocalDateTime end) {

    public TimeWindow {
        Objects.requireNonNull(start, "时间窗开始时间不能为空");
        Objects.requireNonNull(end, "时间窗结束时间不能为空");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("时间窗结束时间必须晚于开始时间");
        }
    }

    public boolean overlaps(TimeWindow other) {
        if (other == null) {
            return false;
        }
        return this.start.isBefore(other.end) && other.start.isBefore(this.end);
    }

    public boolean contains(LocalDateTime point) {
        return point != null && !point.isBefore(start) && point.isBefore(end);
    }

    public long durationHours() {
        return java.time.Duration.between(start, end).toMinutes() / 60;
    }
}
