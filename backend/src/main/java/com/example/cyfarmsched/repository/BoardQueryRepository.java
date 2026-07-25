package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.model.DispatchBoard;
import com.example.cyfarmsched.model.MaintenanceReminder;
import com.example.cyfarmsched.model.TrackPoint;
import com.example.cyfarmsched.model.WorkRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class BoardQueryRepository {
    private final JdbcTemplate jdbc;

    public BoardQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<WorkRecord> findRecords() {
        return jdbc.query("SELECT * FROM work_records ORDER BY work_date DESC LIMIT 30", RowMappers.RECORD_MAPPER);
    }

    public List<MaintenanceReminder> findReminders() {
        return jdbc.query("SELECT * FROM maintenance_reminders ORDER BY remaining_hours ASC", RowMappers.MAINT_MAPPER);
    }

    public List<TrackPoint> findTracks() {
        List<TrackPoint> list = jdbc.query(
                "SELECT m.code as machine_code, COALESCE(ft.task_type, '待命') as task_type, " +
                        "DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i') as captured_at, " +
                        "116.316 + (m.id * 0.003) as longitude, 39.985 + (m.id * 0.002) as latitude, " +
                        "CASE WHEN m.status='作业中' THEN 8.2 ELSE 0 END as speed, " +
                        "m.field_name as field_boundary FROM machines m " +
                        "LEFT JOIN farm_tasks ft ON m.code=ft.machine_code AND ft.status IN ('已派单','作业中') " +
                        "ORDER BY m.code",
                RowMappers.TRACK_MAPPER);
        if (list.isEmpty()) {
            return List.of(
                    new TrackPoint("NJ-2026-001", "耕地", "2026-05-31 08:10", 116.316, 39.985, 8.2, "北岭 1 号田"),
                    new TrackPoint("NJ-2026-001", "耕地", "2026-05-31 09:20", 116.322, 39.988, 7.6, "北岭 1 号田"),
                    new TrackPoint("NJ-2026-001", "耕地", "2026-05-31 10:30", 116.329, 39.991, 8.8, "北岭 1 号田"),
                    new TrackPoint("NJ-2026-002", "播种", "2026-05-30 15:00", 116.301, 39.972, 6.4, "西坡旱地"));
        }
        return list;
    }

    public DispatchBoard computeBoard() {
        long pending = countTaskStatus("待派单");
        long dispatched = countTaskStatus("已派单");
        long idleCount = countMachineStatus("空闲");

        List<String> working = jdbc.query(
                "SELECT CONCAT(m.code, ' ', COALESCE(ft.task_type, ''), ' ', COALESCE(ft.field_name, '')) " +
                        "FROM machines m LEFT JOIN farm_tasks ft ON m.code=ft.machine_code AND ft.status IN (?, ?) " +
                        "WHERE m.status = ?",
                (rs, rn) -> rs.getString(1).trim(),
                "已派单", "作业中", "作业中");

        List<String> maint = jdbc.query(
                "SELECT CONCAT(machine_code, ' ', title) FROM maintenance_reminders WHERE remaining_hours <= 20 ORDER BY remaining_hours ASC LIMIT 5",
                (rs, rn) -> rs.getString(1));

        List<Integer> areas = jdbc.query(
                "SELECT COALESCE(SUM(area_mu), 0) FROM work_records WHERE work_date >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) GROUP BY work_date ORDER BY work_date ASC",
                (rs, rn) -> rs.getInt(1));
        List<String> labels = jdbc.query(
                "SELECT DATE_FORMAT(DATE_SUB(CURDATE(), INTERVAL n DAY), '%c/%e') FROM " +
                        "(SELECT 0 AS n UNION SELECT 1 UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5 UNION SELECT 6) days ORDER BY n DESC",
                (rs, rn) -> rs.getString(1));

        return new DispatchBoard(
                (int) (pending + dispatched),
                (int) idleCount,
                working,
                maint.size() > 5 ? maint.subList(0, 5) : maint,
                areas.isEmpty() ? List.of(0, 0, 0, 0, 0, 0, 0) : areas,
                labels.isEmpty() ? List.of("-", "-", "-", "-", "-", "-", "-") : labels);
    }

    public Map<String, Object> computeStats() {
        Double area = jdbc.queryForObject("SELECT COALESCE(SUM(area_mu), 0) FROM work_records", Double.class);
        Double hours = jdbc.queryForObject("SELECT COALESCE(SUM(actual_hours), 0) FROM work_records", Double.class);
        Double fuel = jdbc.queryForObject("SELECT COALESCE(SUM(fuel_cost), 0) FROM work_records", Double.class);
        return Map.of("totalAreaMu", area != null ? area : 0.0,
                "totalHours", hours != null ? hours : 0.0,
                "fuelCost", fuel != null ? fuel : 0.0);
    }

    private long countTaskStatus(String status) {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks WHERE status = ?", Long.class, status);
        return c != null ? c : 0;
    }

    private long countMachineStatus(String status) {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM machines WHERE status = ?", Long.class, status);
        return c != null ? c : 0;
    }
}
