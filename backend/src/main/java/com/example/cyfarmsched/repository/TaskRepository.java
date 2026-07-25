package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.DispatchHistory;
import com.example.cyfarmsched.model.DispatchRequest;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.TaskRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Repository
public class TaskRepository {
    private final JdbcTemplate jdbc;

    public TaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<FarmTask> findAll() {
        return jdbc.query(
                "SELECT * FROM farm_tasks ORDER BY CASE status " +
                        "WHEN '待派单' THEN 1 WHEN '已派单' THEN 2 WHEN '作业中' THEN 3 " +
                        "WHEN '已完成' THEN 4 WHEN '已取消' THEN 5 ELSE 6 END, created_at DESC",
                RowMappers.TASK_MAPPER);
    }

    public FarmTask findById(Long id) {
        List<FarmTask> list = jdbc.query("SELECT * FROM farm_tasks WHERE id = ?", RowMappers.TASK_MAPPER, id);
        if (list.isEmpty()) {
            throw BusinessException.notFound("任务不存在: " + id);
        }
        return list.get(0);
    }

    public FarmTask lockForUpdate(Long id) {
        List<FarmTask> list = jdbc.query(
                "SELECT * FROM farm_tasks WHERE id = ? FOR UPDATE",
                RowMappers.TASK_MAPPER, id);
        if (list.isEmpty()) {
            throw BusinessException.notFound("任务不存在: " + id);
        }
        return list.get(0);
    }

    public void lockMachineForUpdate(String code) {
        jdbc.queryForRowSet("SELECT code FROM machines WHERE code = ? FOR UPDATE", code);
    }

    public void lockDriverForUpdate(String name) {
        jdbc.queryForRowSet("SELECT name FROM drivers WHERE name = ? FOR UPDATE", name);
    }

    public Long insert(TaskRequest req) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO farm_tasks (task_type, field_name, area_mu, estimated_hours, status, priority, planned_start, planned_end, idempotency_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[]{"id"});
            ps.setString(1, req.type());
            ps.setString(2, req.field());
            ps.setDouble(3, req.areaMu());
            ps.setDouble(4, req.estimatedHours());
            ps.setString(5, AppConstants.TASK_PENDING);
            ps.setString(6, req.priority() != null ? req.priority() : "中");
            ps.setTimestamp(7, req.plannedStart() != null && !req.plannedStart().isBlank()
                    ? Timestamp.valueOf(LocalDateTime.parse(req.plannedStart(), RowMappers.DT_FMT)) : null);
            ps.setTimestamp(8, req.plannedEnd() != null && !req.plannedEnd().isBlank()
                    ? Timestamp.valueOf(LocalDateTime.parse(req.plannedEnd(), RowMappers.DT_FMT)) : null);
            ps.setString(9, req.idempotencyKey());
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        return Objects.requireNonNull(key).longValue();
    }

    public int updatePending(Long id, TaskRequest req) {
        return jdbc.update(
                "UPDATE farm_tasks SET task_type=?, field_name=?, area_mu=?, estimated_hours=?, priority=?, planned_start=?, planned_end=? WHERE id=? AND status=?",
                req.type(), req.field(), req.areaMu(), req.estimatedHours(),
                req.priority() != null ? req.priority() : "中",
                req.plannedStart() != null && !req.plannedStart().isBlank()
                        ? Timestamp.valueOf(LocalDateTime.parse(req.plannedStart(), RowMappers.DT_FMT)) : null,
                req.plannedEnd() != null && !req.plannedEnd().isBlank()
                        ? Timestamp.valueOf(LocalDateTime.parse(req.plannedEnd(), RowMappers.DT_FMT)) : null,
                id, AppConstants.TASK_PENDING);
    }

    public int delete(Long id) {
        return jdbc.update("DELETE FROM farm_tasks WHERE id = ?", id);
    }

    public int transitionStatus(Long id, String expectedStatus, String newStatus) {
        return jdbc.update(
                "UPDATE farm_tasks SET status=? WHERE id=? AND status=?",
                newStatus, id, expectedStatus);
    }

    public int transitionStatusMulti(Long id, List<String> expectedStatuses, String newStatus) {
        String placeholders = String.join(",", expectedStatuses.stream().map(s -> "?").toArray(String[]::new));
        Object[] params = new Object[expectedStatuses.size() + 2];
        params[0] = newStatus;
        params[1] = id;
        for (int i = 0; i < expectedStatuses.size(); i++) {
            params[i + 2] = expectedStatuses.get(i);
        }
        return jdbc.update(
                "UPDATE farm_tasks SET status=? WHERE id=? AND status IN (" + placeholders + ")",
                params);
    }

    public int assignResources(Long id, DispatchRequest req) {
        return jdbc.update(
                "UPDATE farm_tasks SET status=?, machine_code=?, driver_name=?, planned_start=?, planned_end=? WHERE id=? AND status=?",
                AppConstants.TASK_DISPATCHED, req.machineCode(), req.driverName(),
                req.plannedStart() != null ? Timestamp.valueOf(LocalDateTime.parse(req.plannedStart(), RowMappers.DT_FMT)) : null,
                req.plannedEnd() != null ? Timestamp.valueOf(LocalDateTime.parse(req.plannedEnd(), RowMappers.DT_FMT)) : null,
                id, AppConstants.TASK_PENDING);
    }

    public int reassignResources(Long id, DispatchRequest req) {
        return jdbc.update(
                "UPDATE farm_tasks SET machine_code=?, driver_name=?, planned_start=?, planned_end=? WHERE id=? AND status IN (?, ?)",
                req.machineCode(), req.driverName(),
                req.plannedStart() != null ? Timestamp.valueOf(LocalDateTime.parse(req.plannedStart(), RowMappers.DT_FMT)) : null,
                req.plannedEnd() != null ? Timestamp.valueOf(LocalDateTime.parse(req.plannedEnd(), RowMappers.DT_FMT)) : null,
                id, AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
    }

    public boolean hasTimeWindowConflict(String resourceColumn, String resourceValue, LocalDateTime start, LocalDateTime end, Long excludeTaskId) {
        String sql = "SELECT COUNT(*) FROM farm_tasks WHERE " + resourceColumn + " = ? AND status IN (?, ?) " +
                "AND planned_start IS NOT NULL AND planned_end IS NOT NULL AND planned_start < ? AND planned_end > ?";
        if (excludeTaskId != null) {
            sql += " AND id != ?";
        }
        Integer count;
        if (excludeTaskId != null) {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS,
                    Timestamp.valueOf(end), Timestamp.valueOf(start), excludeTaskId);
        } else {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS,
                    Timestamp.valueOf(end), Timestamp.valueOf(start));
        }
        return count != null && count > 0;
    }

    public boolean existsActiveTaskOnResource(String resourceColumn, String resourceValue, Long excludeTaskId) {
        String sql = "SELECT COUNT(*) FROM farm_tasks WHERE " + resourceColumn + " = ? AND status IN (?, ?)";
        if (excludeTaskId != null) {
            sql += " AND id != ?";
        }
        Integer count;
        if (excludeTaskId != null) {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS, excludeTaskId);
        } else {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
        }
        return count != null && count > 0;
    }

    public boolean hasInProgressTaskOnResource(String resourceColumn, String resourceValue, Long excludeTaskId) {
        String sql = "SELECT COUNT(*) FROM farm_tasks WHERE " + resourceColumn + " = ? AND status = ?";
        if (excludeTaskId != null) {
            sql += " AND id != ?";
        }
        Integer count;
        if (excludeTaskId != null) {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_IN_PROGRESS, excludeTaskId);
        } else {
            count = jdbc.queryForObject(sql, Integer.class, resourceValue,
                    AppConstants.TASK_IN_PROGRESS);
        }
        return count != null && count > 0;
    }

    public FarmTask findByIdempotencyKey(String key) {
        if (key == null || key.isBlank()) return null;
        List<FarmTask> list = jdbc.query("SELECT * FROM farm_tasks WHERE idempotency_key = ?", RowMappers.TASK_MAPPER, key);
        return list.isEmpty() ? null : list.get(0);
    }

    public void insertHistory(DispatchHistory h) {
        jdbc.update(
                "INSERT INTO dispatch_history (task_id, action, from_status, to_status, machine_code, driver_name, operator, remark, idempotency_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                h.taskId(), h.action(), h.fromStatus(), h.toStatus(),
                h.machineCode(), h.driverName(), h.operator() != null ? h.operator() : "系统",
                h.remark(), h.idempotencyKey());
    }

    public boolean existsHistoryByIdempotencyKey(Long taskId, String action, String key) {
        if (key == null || key.isBlank()) return false;
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_history WHERE task_id = ? AND action = ? AND idempotency_key = ?",
                Integer.class, taskId, action, key);
        return count != null && count > 0;
    }

    public DispatchHistory findHistoryByIdempotencyKey(Long taskId, String action, String key) {
        if (key == null || key.isBlank()) return null;
        List<DispatchHistory> list = jdbc.query(
                "SELECT * FROM dispatch_history WHERE task_id = ? AND action = ? AND idempotency_key = ? ORDER BY created_at DESC LIMIT 1",
                RowMappers.HIST_MAPPER, taskId, action, key);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<DispatchHistory> findHistoryByTaskId(Long taskId) {
        return jdbc.query("SELECT * FROM dispatch_history WHERE task_id = ? ORDER BY created_at DESC", RowMappers.HIST_MAPPER, taskId);
    }

    public long countByStatus(String status) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks WHERE status = ?", Integer.class, status);
        return c != null ? c : 0;
    }

    public List<FarmTask> findActiveTasksByMachine(String machineCode) {
        return jdbc.query(
                "SELECT * FROM farm_tasks WHERE machine_code = ? AND status IN (?, ?) ORDER BY planned_start",
                RowMappers.TASK_MAPPER, machineCode, AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
    }

    public List<FarmTask> findActiveTasksByDriver(String driverName) {
        return jdbc.query(
                "SELECT * FROM farm_tasks WHERE driver_name = ? AND status IN (?, ?) ORDER BY planned_start",
                RowMappers.TASK_MAPPER, driverName, AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
    }
}
