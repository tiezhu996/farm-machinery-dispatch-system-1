package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class MachineRepository {
    private final JdbcTemplate jdbc;

    public MachineRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Machine> findAll() {
        List<Machine> list = jdbc.query("SELECT * FROM machines ORDER BY code", RowMappers.MACHINE_MAPPER);
        return list.stream().map(m -> {
            String currentTask = "";
            if (AppConstants.STATUS_WORKING.equals(m.status())) {
                List<FarmTask> tasks = jdbc.query(
                        "SELECT * FROM farm_tasks WHERE machine_code = ? AND status IN (?, ?) LIMIT 1",
                        RowMappers.TASK_MAPPER, m.code(), AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
                if (!tasks.isEmpty()) {
                    currentTask = tasks.get(0).type() + " · " + tasks.get(0).field();
                }
            }
            return new Machine(m.id(), m.code(), m.name(), m.model(), m.purchasedAt(),
                    m.horsepower(), m.field(), m.status(), m.qrCode(), m.photoUrl(),
                    m.workHours(), currentTask);
        }).toList();
    }

    public List<Machine> findAvailableForWindow(java.time.LocalDateTime start, java.time.LocalDateTime end) {
        List<Machine> candidates = jdbc.query(
                "SELECT * FROM machines WHERE status = ? ORDER BY work_hours ASC",
                RowMappers.MACHINE_MAPPER, AppConstants.STATUS_IDLE);
        return candidates.stream().filter(m -> {
            Long count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM farm_tasks WHERE machine_code = ? AND status IN (?, ?) " +
                            "AND planned_start IS NOT NULL AND planned_end IS NOT NULL AND planned_start < ? AND planned_end > ?",
                    Long.class, m.code(), AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS,
                    java.sql.Timestamp.valueOf(end), java.sql.Timestamp.valueOf(start));
            return count == null || count == 0;
        }).toList();
    }

    public void updateStatus(String code, String status) {
        jdbc.update("UPDATE machines SET status=? WHERE code=?", status, code);
    }

    public long countByStatus(String status) {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM machines WHERE status = ?", Long.class, status);
        return c != null ? c : 0;
    }

    public List<String> findWorkingDescriptions() {
        return jdbc.query(
                "SELECT CONCAT(m.code, ' ', COALESCE(ft.task_type, ''), ' ', COALESCE(ft.field_name, '')) " +
                        "FROM machines m LEFT JOIN farm_tasks ft ON m.code=ft.machine_code AND ft.status IN (?, ?) " +
                        "WHERE m.status = ?",
                (rs, rn) -> rs.getString(1).trim(),
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS, AppConstants.STATUS_WORKING);
    }
}
