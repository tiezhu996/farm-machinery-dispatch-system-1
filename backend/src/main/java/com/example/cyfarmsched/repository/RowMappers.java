package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.model.*;
import org.springframework.jdbc.core.RowMapper;

import java.time.format.DateTimeFormatter;

final class RowMappers {
    static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static final DateTimeFormatter D_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    static final RowMapper<Machine> MACHINE_MAPPER = (rs, rowNum) -> new Machine(
            String.valueOf(rs.getLong("id")),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("model"),
            "",
            rs.getInt("horsepower"),
            rs.getString("field_name"),
            rs.getString("status"),
            rs.getString("qr_code"),
            "",
            rs.getDouble("work_hours"),
            ""
    );

    static final RowMapper<Driver> DRIVER_MAPPER = (rs, rowNum) -> new Driver(
            String.valueOf(rs.getLong("id")),
            rs.getString("name"),
            rs.getString("license_no"),
            rs.getString("phone"),
            rs.getString("shift_name"),
            rs.getString("rest_day"),
            rs.getDouble("month_area_mu"),
            rs.getDouble("rating"),
            rs.getString("status")
    );

    static final RowMapper<FarmTask> TASK_MAPPER = (rs, rowNum) -> new FarmTask(
            rs.getLong("id"),
            rs.getString("task_type"),
            rs.getString("field_name"),
            rs.getDouble("area_mu"),
            rs.getDouble("estimated_hours"),
            rs.getString("status"),
            rs.getString("priority"),
            rs.getString("machine_code"),
            rs.getString("driver_name"),
            rs.getString("planned_start") != null ? rs.getTimestamp("planned_start").toLocalDateTime().format(DT_FMT) : null,
            rs.getString("planned_end") != null ? rs.getTimestamp("planned_end").toLocalDateTime().format(DT_FMT) : null,
            rs.getString("idempotency_key"),
            rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime().format(DT_FMT) : null,
            rs.getTimestamp("updated_at") != null ? rs.getTimestamp("updated_at").toLocalDateTime().format(DT_FMT) : null
    );

    static final RowMapper<WorkRecord> RECORD_MAPPER = (rs, rowNum) -> new WorkRecord(
            String.valueOf(rs.getLong("id")),
            rs.getString("machine_code"),
            rs.getString("driver_name"),
            rs.getDate("work_date").toLocalDate().format(D_FMT),
            rs.getString("task_type"),
            rs.getDouble("actual_hours"),
            rs.getDouble("fuel_liters"),
            rs.getDouble("area_mu"),
            rs.getDouble("fuel_cost")
    );

    static final RowMapper<MaintenanceReminder> MAINT_MAPPER = (rs, rowNum) -> new MaintenanceReminder(
            String.valueOf(rs.getLong("id")),
            rs.getString("machine_code"),
            rs.getString("title"),
            rs.getDate("due_date").toLocalDate().format(D_FMT),
            rs.getInt("remaining_hours"),
            rs.getString("level_name"),
            rs.getString("last_service_record")
    );

    static final RowMapper<DispatchHistory> HIST_MAPPER = (rs, rowNum) -> new DispatchHistory(
            rs.getLong("id"),
            rs.getLong("task_id"),
            rs.getString("action"),
            rs.getString("from_status"),
            rs.getString("to_status"),
            rs.getString("machine_code"),
            rs.getString("driver_name"),
            rs.getString("operator"),
            rs.getString("remark"),
            rs.getString("idempotency_key"),
            rs.getTimestamp("created_at").toLocalDateTime().format(DT_FMT)
    );

    static final RowMapper<TrackPoint> TRACK_MAPPER = (rs, rowNum) -> new TrackPoint(
            rs.getString("machine_code"),
            rs.getString("task_type"),
            rs.getString("captured_at"),
            rs.getDouble("longitude"),
            rs.getDouble("latitude"),
            rs.getDouble("speed"),
            rs.getString("field_boundary")
    );

    private RowMappers() {
    }
}
