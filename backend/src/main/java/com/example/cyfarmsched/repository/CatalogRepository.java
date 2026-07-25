package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public class CatalogRepository {

    private final JdbcTemplate jdbc;

    public CatalogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Machine> MACHINE_MAPPER = (rs, rowNum) -> new Machine(
            String.valueOf(rs.getLong("id")),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("model"),
            rs.getString("purchased_at"),
            rs.getInt("horsepower"),
            rs.getString("field_name"),
            rs.getString("status"),
            rs.getString("qr_code"),
            rs.getString("photo_url"),
            rs.getDouble("work_hours"),
            rs.getString("current_task"));

    private static final RowMapper<Driver> DRIVER_MAPPER = (rs, rowNum) -> new Driver(
            String.valueOf(rs.getLong("id")),
            rs.getString("name"),
            rs.getString("license_no"),
            rs.getString("phone"),
            rs.getString("shift_name"),
            rs.getString("rest_day"),
            rs.getDouble("month_area_mu"),
            rs.getDouble("rating"),
            rs.getString("status"));

    private static final RowMapper<WorkRecord> RECORD_MAPPER = (rs, rowNum) -> new WorkRecord(
            String.valueOf(rs.getLong("id")),
            rs.getString("machine_code"),
            rs.getString("driver_name"),
            rs.getString("work_date"),
            rs.getString("task_type"),
            rs.getDouble("actual_hours"),
            rs.getDouble("fuel_liters"),
            rs.getDouble("area_mu"),
            rs.getDouble("fuel_cost"));

    private static final RowMapper<MaintenanceReminder> REMINDER_MAPPER = (rs, rowNum) -> new MaintenanceReminder(
            String.valueOf(rs.getLong("id")),
            rs.getString("machine_code"),
            rs.getString("title"),
            rs.getString("due_date"),
            rs.getInt("remaining_hours"),
            rs.getString("level_name"),
            rs.getString("last_service_record"));

    private static final RowMapper<TrackPoint> TRACK_MAPPER = (rs, rowNum) -> new TrackPoint(
            rs.getString("machine_code"),
            rs.getString("task_type"),
            rs.getString("captured_at"),
            rs.getDouble("longitude"),
            rs.getDouble("latitude"),
            rs.getDouble("speed"),
            rs.getString("field_boundary"));

    private static final RowMapper<DashboardItem> ITEM_MAPPER = (rs, rowNum) -> new DashboardItem(
            rs.getString("id"),
            rs.getString("title"),
            rs.getString("description"),
            rs.getString("status"),
            rs.getInt("score"));

    public List<Machine> machines() {
        return jdbc.query("""
                        SELECT m.*,
                          (SELECT CONCAT(t.task_type, '·', t.field_name)
                             FROM farm_tasks t
                            WHERE t.assigned_machine_code = m.code
                              AND t.status IN (?, ?)
                            ORDER BY t.planned_start_at ASC LIMIT 1) AS current_task
                        FROM machines m
                        ORDER BY m.code
                        """,
                MACHINE_MAPPER, AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);
    }

    public Machine machineByCode(String code) {
        List<Machine> list = jdbc.query("SELECT * FROM machines WHERE code = ?", MACHINE_MAPPER, code);
        return list.isEmpty() ? null : list.get(0);
    }

    public Machine lockMachine(String code) {
        List<Machine> list = jdbc.query("SELECT * FROM machines WHERE code = ? FOR UPDATE", MACHINE_MAPPER, code);
        return list.isEmpty() ? null : list.get(0);
    }

    public void setMachineCurrentTask(String code, String currentTask) {
        jdbc.update("UPDATE machines SET current_task = ? WHERE code = ?",
                currentTask == null ? null : currentTask, code);
    }

    public void incrementMachineWorkHours(String code, double hours) {
        jdbc.update("UPDATE machines SET work_hours = work_hours + ? WHERE code = ?", hours, code);
    }

    /**
     * Recompute a machine's status from active task assignments.
     * Semantics: any WORKING task -> 作业中; only DISPATCHED tasks -> 已派单; else -> 空闲.
     * Repair status is never overwritten.
     */
    public void recomputeMachineStatus(String code, Long excludeTaskId) {
        if (code == null) return;
        Integer working = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_machine_code = ? AND status = ?
                          AND (? IS NULL OR id <> ?)
                        """,
                Integer.class, code, AppConstants.TASK_WORKING, excludeTaskId, excludeTaskId);
        Integer dispatched = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_machine_code = ? AND status = ?
                          AND (? IS NULL OR id <> ?)
                        """,
                Integer.class, code, AppConstants.TASK_DISPATCHED, excludeTaskId, excludeTaskId);
        boolean hasWorking = working != null && working > 0;
        boolean hasDispatched = dispatched != null && dispatched > 0;
        String newStatus = hasWorking ? AppConstants.MACHINE_WORKING
                : hasDispatched ? AppConstants.MACHINE_DISPATCHED
                : AppConstants.MACHINE_IDLE;
        jdbc.update("UPDATE machines SET status = ? WHERE code = ? AND status <> ?",
                newStatus, code, AppConstants.MACHINE_REPAIR);
        if (hasWorking || hasDispatched) {
            jdbc.update("""
                            UPDATE machines m SET current_task = (
                              SELECT CONCAT(t.task_type, '·', t.field_name) FROM farm_tasks t
                              WHERE t.assigned_machine_code = m.code
                                AND t.status IN (?, ?)
                                AND (? IS NULL OR t.id <> ?)
                              ORDER BY CASE t.status WHEN ? THEN 0 ELSE 1 END, t.planned_start_at ASC LIMIT 1
                            ) WHERE m.code = ?
                            """,
                    AppConstants.TASK_WORKING, AppConstants.TASK_DISPATCHED,
                    excludeTaskId, excludeTaskId,
                    AppConstants.TASK_WORKING, code);
        } else {
            jdbc.update("UPDATE machines SET current_task = NULL WHERE code = ?", code);
        }
    }

    public List<Driver> drivers() {
        return jdbc.query("SELECT * FROM drivers ORDER BY id", DRIVER_MAPPER);
    }

    public Driver driverById(Long id) {
        List<Driver> list = jdbc.query("SELECT * FROM drivers WHERE id = ?", DRIVER_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public Driver lockDriver(Long id) {
        List<Driver> list = jdbc.query("SELECT * FROM drivers WHERE id = ? FOR UPDATE", DRIVER_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * Recompute a driver's status from active task assignments.
     * Semantics: any WORKING task -> 作业中; only DISPATCHED tasks -> 已派单; else -> 可派单.
     * Rest status is never overwritten.
     */
    public void recomputeDriverStatus(Long driverId, Long excludeTaskId) {
        if (driverId == null) return;
        Integer working = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_driver_id = ? AND status = ?
                          AND (? IS NULL OR id <> ?)
                        """,
                Integer.class, driverId, AppConstants.TASK_WORKING, excludeTaskId, excludeTaskId);
        Integer dispatched = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM farm_tasks
                        WHERE assigned_driver_id = ? AND status = ?
                          AND (? IS NULL OR id <> ?)
                        """,
                Integer.class, driverId, AppConstants.TASK_DISPATCHED, excludeTaskId, excludeTaskId);
        boolean hasWorking = working != null && working > 0;
        boolean hasDispatched = dispatched != null && dispatched > 0;
        String newStatus = hasWorking ? AppConstants.DRIVER_WORKING
                : hasDispatched ? AppConstants.DRIVER_DISPATCHED
                : AppConstants.DRIVER_IDLE;
        jdbc.update("UPDATE drivers SET status = ? WHERE id = ? AND status <> ?",
                newStatus, driverId, AppConstants.DRIVER_REST);
    }

    public List<WorkRecord> records() {
        return jdbc.query("SELECT * FROM work_records ORDER BY work_date DESC, id DESC LIMIT 200", RECORD_MAPPER);
    }

    public int insertWorkRecord(String machineCode, String driverName, String taskType,
                                double actualHours, double areaMu) {
        return jdbc.update("""
                        INSERT INTO work_records
                          (machine_code, driver_name, work_date, task_type, actual_hours,
                           fuel_liters, area_mu, fuel_cost)
                        VALUES (?, ?, CURDATE(), ?, ?, ?, ?, ?)
                        """,
                machineCode, driverName, taskType, actualHours,
                Math.round(actualHours * 8.5 * 100.0) / 100.0,
                areaMu,
                Math.round(actualHours * 8.5 * 7.6 * 100.0) / 100.0);
    }

    public List<WorkRecord> recordsLastNDays(int days) {
        return jdbc.query("""
                        SELECT * FROM work_records
                        WHERE work_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY)
                        ORDER BY work_date ASC
                        """,
                RECORD_MAPPER, days);
    }

    public List<MaintenanceReminder> reminders() {
        return jdbc.query("SELECT * FROM maintenance_reminders ORDER BY remaining_hours ASC", REMINDER_MAPPER);
    }

    public List<TrackPoint> tracks() {
        return jdbc.query("SELECT * FROM track_points ORDER BY captured_at DESC LIMIT 50", TRACK_MAPPER);
    }

    public List<DashboardItem> items() {
        return jdbc.query("SELECT * FROM dashboard_items ORDER BY id", ITEM_MAPPER);
    }

    public int countIdleMachines() {
        Long c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM machines WHERE status = ?", Long.class, AppConstants.MACHINE_IDLE);
        return c == null ? 0 : c.intValue();
    }

    public List<String> workingMachines() {
        return jdbc.query("""
                        SELECT CONCAT(m.code, ' ', COALESCE(NULLIF(m.current_task, ''), '作业中'))
                        FROM machines m
                        WHERE m.status = ?
                        ORDER BY m.code
                        """,
                        (rs, rowNum) -> rs.getString(1),
                AppConstants.MACHINE_WORKING);
    }

    public List<String> dueMaintenance() {
        return jdbc.query("""
                        SELECT CONCAT(machine_code, ' ', title)
                        FROM maintenance_reminders
                        WHERE remaining_hours <= ?
                        ORDER BY remaining_hours ASC
                        """,
                        (rs, rowNum) -> rs.getString(1),
                AppConstants.MAINTENANCE_WARNING_HOURS);
    }

    public java.util.Map<String, Object> stats() {
        Double area = jdbc.queryForObject("SELECT COALESCE(SUM(area_mu),0) FROM work_records", Double.class);
        Double hours = jdbc.queryForObject("SELECT COALESCE(SUM(actual_hours),0) FROM work_records", Double.class);
        Double fuel = jdbc.queryForObject("SELECT COALESCE(SUM(fuel_cost),0) FROM work_records", Double.class);
        return java.util.Map.of(
                "totalAreaMu", area == null ? 0 : area,
                "totalHours", hours == null ? 0 : hours,
                "fuelCost", fuel == null ? 0 : fuel);
    }

    public List<Integer> sevenDayAreas() {
        List<Integer> result = new java.util.ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            Number v = jdbc.queryForObject(
                    "SELECT COALESCE(SUM(area_mu),0) FROM work_records WHERE work_date = ?",
                    Number.class, d);
            result.add(v == null ? 0 : v.intValue());
        }
        return result;
    }

    public List<String> sevenDayLabels() {
        List<String> labels = new java.util.ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            labels.add(String.format("%d/%d", d.getMonthValue(), d.getDayOfMonth()));
        }
        return labels;
    }
}
