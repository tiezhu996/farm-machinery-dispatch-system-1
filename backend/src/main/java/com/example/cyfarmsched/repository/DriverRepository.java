package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.Driver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class DriverRepository {
    private final JdbcTemplate jdbc;

    public DriverRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Driver> findAll() {
        return jdbc.query("SELECT * FROM drivers ORDER BY name", RowMappers.DRIVER_MAPPER);
    }

    public List<Driver> findAvailableForWindow(java.time.LocalDateTime start, java.time.LocalDateTime end) {
        List<Driver> candidates = jdbc.query(
                "SELECT * FROM drivers WHERE status = ? ORDER BY rating DESC, month_area_mu ASC",
                RowMappers.DRIVER_MAPPER, AppConstants.STATUS_IDLE);
        return candidates.stream().filter(d -> {
            Long count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM farm_tasks WHERE driver_name = ? AND status IN (?, ?) " +
                            "AND planned_start IS NOT NULL AND planned_end IS NOT NULL AND planned_start < ? AND planned_end > ?",
                    Long.class, d.name(), AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS,
                    java.sql.Timestamp.valueOf(end), java.sql.Timestamp.valueOf(start));
            return count == null || count == 0;
        }).toList();
    }

    public void updateStatus(String name, String status) {
        jdbc.update("UPDATE drivers SET status=? WHERE name=?", status, name);
    }
}
