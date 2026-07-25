package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.TaskDispatchHistory;
import com.example.cyfarmsched.model.TaskStatus;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class TaskRepository {

    private final JdbcTemplate jdbc;

    public TaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<FarmTask> TASK_MAPPER = (rs, rowNum) -> new FarmTask(
            rs.getLong("id"),
            rs.getString("task_no"),
            rs.getString("task_type"),
            rs.getString("field_name"),
            rs.getDouble("area_mu"),
            rs.getDouble("estimated_hours"),
            rs.getString("status"),
            rs.getString("priority"),
            toLdt(rs.getTimestamp("planned_start_at")),
            toLdt(rs.getTimestamp("planned_end_at")),
            rs.getString("assigned_machine_code"),
            rs.getObject("assigned_driver_id", Long.class),
            rs.getString("driver_name"),
            toLdt(rs.getTimestamp("actual_start_at")),
            toLdt(rs.getTimestamp("actual_end_at")),
            rs.getObject("actual_hours", Double.class),
            rs.getObject("actual_area_mu", Double.class),
            rs.getString("notes"),
            rs.getString("idempotency_key"),
            rs.getInt("version"),
            toLdt(rs.getTimestamp("created_at")),
            toLdt(rs.getTimestamp("updated_at")));

    static final RowMapper<TaskDispatchHistory> HISTORY_MAPPER = (rs, rowNum) -> new TaskDispatchHistory(
            rs.getLong("id"),
            rs.getLong("task_id"),
            rs.getString("action"),
            rs.getString("from_status"),
            rs.getString("to_status"),
            rs.getString("machine_code"),
            rs.getObject("driver_id", Long.class),
            rs.getString("driver_name"),
            rs.getString("reason"),
            rs.getString("idempotency_key"),
            rs.getString("operator"),
            toLdt(rs.getTimestamp("created_at")));

    private static LocalDateTime toLdt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    public List<FarmTask> findAll() {
        return jdbc.query("""
                        SELECT t.*, d.name AS driver_name
                        FROM farm_tasks t
                        LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                        ORDER BY t.planned_start_at DESC, t.id DESC
                        """,
                TASK_MAPPER);
    }

    public Optional<FarmTask> findById(Long id) {
        try {
            return Optional.ofNullable(jdbc.queryForObject("""
                            SELECT t.*, d.name AS driver_name
                            FROM farm_tasks t
                            LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                            WHERE t.id = ?
                            """,
                    TASK_MAPPER, id));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public FarmTask lockById(Long id) {
        try {
            return jdbc.queryForObject("""
                            SELECT t.*, d.name AS driver_name
                            FROM farm_tasks t
                            LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                            WHERE t.id = ?
                            FOR UPDATE
                            """,
                    TASK_MAPPER, id);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    public Optional<FarmTask> findByIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(jdbc.queryForObject("""
                            SELECT t.*, d.name AS driver_name
                            FROM farm_tasks t
                            LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                            WHERE t.idempotency_key = ?
                            """,
                    TASK_MAPPER, key));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public FarmTask insert(FarmTask task) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                            INSERT INTO farm_tasks
                              (task_no, task_type, field_name, area_mu, estimated_hours, status, priority,
                               planned_start_at, planned_end_at, assigned_machine_code, assigned_driver_id,
                               actual_start_at, actual_end_at, actual_hours, actual_area_mu, notes,
                               idempotency_key, version)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
                            """,
                    Statement.RETURN_GENERATED_KEYS);
            int i = 1;
            ps.setString(i++, task.taskNo());
            ps.setString(i++, task.type());
            ps.setString(i++, task.field());
            ps.setDouble(i++, task.areaMu());
            ps.setDouble(i++, task.estimatedHours());
            ps.setString(i++, task.status());
            ps.setString(i++, task.priority());
            ps.setTimestamp(i++, Timestamp.valueOf(task.plannedStartAt()));
            ps.setTimestamp(i++, Timestamp.valueOf(task.plannedEndAt()));
            if (task.assignedMachineCode() == null) {
                ps.setNull(i++, java.sql.Types.VARCHAR);
            } else {
                ps.setString(i++, task.assignedMachineCode());
            }
            if (task.assignedDriverId() == null) {
                ps.setNull(i++, java.sql.Types.BIGINT);
            } else {
                ps.setLong(i++, task.assignedDriverId());
            }
            if (task.actualStartAt() == null) {
                ps.setNull(i++, java.sql.Types.TIMESTAMP);
            } else {
                ps.setTimestamp(i++, Timestamp.valueOf(task.actualStartAt()));
            }
            if (task.actualEndAt() == null) {
                ps.setNull(i++, java.sql.Types.TIMESTAMP);
            } else {
                ps.setTimestamp(i++, Timestamp.valueOf(task.actualEndAt()));
            }
            if (task.actualHours() == null) {
                ps.setNull(i++, java.sql.Types.DECIMAL);
            } else {
                ps.setDouble(i++, task.actualHours());
            }
            if (task.actualAreaMu() == null) {
                ps.setNull(i++, java.sql.Types.DECIMAL);
            } else {
                ps.setDouble(i++, task.actualAreaMu());
            }
            ps.setString(i++, task.notes());
            ps.setString(i, task.idempotencyKey());
            return ps;
        }, keyHolder);
        Map<String, Object> keys = keyHolder.getKeys();
        long id = -1L;
        if (keys != null && keys.get("id") != null) {
            id = ((Number) keys.get("id")).longValue();
        }
        return findById(id).orElse(task);
    }

    public int updateEditableFields(FarmTask task) {
        return jdbc.update("""
                        UPDATE farm_tasks
                        SET task_type = ?, field_name = ?, area_mu = ?, estimated_hours = ?, priority = ?,
                            planned_start_at = ?, planned_end_at = ?, notes = ?, version = version + 1
                        WHERE id = ? AND version = ? AND status = ?
                        """,
                task.type(), task.field(), task.areaMu(), task.estimatedHours(), task.priority(),
                Timestamp.valueOf(task.plannedStartAt()), Timestamp.valueOf(task.plannedEndAt()),
                task.notes(), task.id(), task.version(), AppConstants.TASK_PENDING);
    }

    public int assignAndTransition(Long taskId, TaskStatus from, TaskStatus to,
                                   String machineCode, Long driverId,
                                   LocalDateTime actualStartAt,
                                   Double actualHours, Double actualAreaMu,
                                   int expectedVersion) {
        StringBuilder sql = new StringBuilder("""
                UPDATE farm_tasks
                SET status = ?, version = version + 1
                """);
        if (machineCode != null) {
            sql.append(", assigned_machine_code = ?");
        }
        if (driverId != null) {
            sql.append(", assigned_driver_id = ?");
        }
        if (actualStartAt != null) {
            sql.append(", actual_start_at = ?");
        }
        if (to == TaskStatus.COMPLETED) {
            sql.append(", actual_end_at = ?, actual_hours = ?, actual_area_mu = ?");
        }
        sql.append(" WHERE id = ? AND version = ? AND status = ?");
        return jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql.toString());
            int i = 1;
            ps.setString(i++, to.label());
            if (machineCode != null) {
                ps.setString(i++, machineCode);
            }
            if (driverId != null) {
                ps.setLong(i++, driverId);
            }
            if (actualStartAt != null) {
                ps.setTimestamp(i++, Timestamp.valueOf(actualStartAt));
            }
            if (to == TaskStatus.COMPLETED) {
                ps.setTimestamp(i++, Timestamp.valueOf(LocalDateTime.now()));
                ps.setObject(i++, actualHours, java.sql.Types.DECIMAL);
                ps.setObject(i++, actualAreaMu, java.sql.Types.DECIMAL);
            }
            ps.setLong(i++, taskId);
            ps.setInt(i++, expectedVersion);
            ps.setString(i, from.label());
            return ps;
        });
    }

    public int clearAssignmentAndTransition(Long taskId, TaskStatus from, TaskStatus to, int expectedVersion) {
        return jdbc.update("""
                        UPDATE farm_tasks
                        SET status = ?, assigned_machine_code = NULL, assigned_driver_id = NULL,
                            version = version + 1
                        WHERE id = ? AND version = ? AND status = ?
                        """,
                to.label(), taskId, expectedVersion, from.label());
    }

    public List<FarmTask> findMachineConflicts(String machineCode, LocalDateTime start, LocalDateTime end, Long excludeTaskId) {
        return jdbc.query("""
                        SELECT t.*, d.name AS driver_name
                        FROM farm_tasks t
                        LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                        WHERE t.assigned_machine_code = ?
                          AND t.status IN (?, ?)
                          AND t.planned_start_at < ?
                          AND t.planned_end_at > ?
                          AND ( ? IS NULL OR t.id <> ? )
                        """,
                TASK_MAPPER, machineCode,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING,
                Timestamp.valueOf(end), Timestamp.valueOf(start),
                excludeTaskId, excludeTaskId);
    }

    public List<FarmTask> findDriverConflicts(Long driverId, LocalDateTime start, LocalDateTime end, Long excludeTaskId) {
        return jdbc.query("""
                        SELECT t.*, d.name AS driver_name
                        FROM farm_tasks t
                        LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                        WHERE t.assigned_driver_id = ?
                          AND t.status IN (?, ?)
                          AND t.planned_start_at < ?
                          AND t.planned_end_at > ?
                          AND ( ? IS NULL OR t.id <> ? )
                        """,
                TASK_MAPPER, driverId,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING,
                Timestamp.valueOf(end), Timestamp.valueOf(start),
                excludeTaskId, excludeTaskId);
    }

    public List<FarmTask> findActiveTasksByMachine(String machineCode) {
        return jdbc.query("""
                        SELECT t.*, d.name AS driver_name
                        FROM farm_tasks t LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                        WHERE t.assigned_machine_code = ?
                          AND t.status IN (?, ?)
                        ORDER BY t.planned_start_at ASC
                        """,
                TASK_MAPPER, machineCode,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);
    }

    public List<FarmTask> findActiveTasksByDriver(Long driverId) {
        return jdbc.query("""
                        SELECT t.*, d.name AS driver_name
                        FROM farm_tasks t LEFT JOIN drivers d ON d.id = t.assigned_driver_id
                        WHERE t.assigned_driver_id = ?
                          AND t.status IN (?, ?)
                        ORDER BY t.planned_start_at ASC
                        """,
                TASK_MAPPER, driverId,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);
    }

    public int countActiveTasksForMachine(String machineCode, Long excludeTaskId) {
        Long c = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_machine_code = ?
                          AND status IN (?, ?)
                          AND (? IS NULL OR id <> ?)
                        """,
                Long.class, machineCode,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING,
                excludeTaskId, excludeTaskId);
        return c == null ? 0 : c.intValue();
    }

    public int countActiveTasksForDriver(Long driverId, Long excludeTaskId) {
        Long c = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_driver_id = ?
                          AND status IN (?, ?)
                          AND (? IS NULL OR id <> ?)
                        """,
                Long.class, driverId,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING,
                excludeTaskId, excludeTaskId);
        return c == null ? 0 : c.intValue();
    }

    public void insertHistory(TaskDispatchHistory h) {
        jdbc.update("""
                        INSERT INTO task_dispatch_history
                          (task_id, action, from_status, to_status, machine_code, driver_id, driver_name,
                           reason, idempotency_key, operator, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                h.taskId(), h.action(), h.fromStatus(), h.toStatus(),
                h.machineCode(), h.driverId(), h.driverName(), h.reason(),
                h.idempotencyKey(), h.operator(),
                h.createdAt() == null ? Timestamp.valueOf(LocalDateTime.now()) : Timestamp.valueOf(h.createdAt()));
    }

    public Optional<TaskDispatchHistory> findHistoryByIdempotencyKey(Long taskId, String action, String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(jdbc.queryForObject("""
                            SELECT * FROM task_dispatch_history
                            WHERE task_id = ? AND action = ? AND idempotency_key = ?
                            """,
                    HISTORY_MAPPER, taskId, action, key));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    public List<TaskDispatchHistory> findHistoryByTaskId(Long taskId) {
        return jdbc.query("""
                        SELECT h.*, COALESCE(d.name, h.driver_name) AS driver_name
                        FROM task_dispatch_history h
                        LEFT JOIN drivers d ON d.id = h.driver_id
                        WHERE h.task_id = ?
                        ORDER BY h.created_at ASC, h.id ASC
                        """,
                HISTORY_MAPPER, taskId);
    }

    public int countByStatus(String status) {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks WHERE status = ?", Long.class, status);
        return c == null ? 0 : c.intValue();
    }

    public int countActiveToday() {
        Long c = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE status IN (?, ?)
                          AND DATE(planned_start_at) <= CURDATE()
                          AND DATE(planned_end_at) >= CURDATE()
                        """,
                Long.class, AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);
        return c == null ? 0 : c.intValue();
    }
}
