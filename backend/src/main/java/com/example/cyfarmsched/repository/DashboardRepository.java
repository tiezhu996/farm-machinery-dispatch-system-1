package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.model.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
public class DashboardRepository {

    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private final JdbcTemplate jdbc;

    public DashboardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- 首页模块描述（UI 展示用的静态聚合，非业务数据）----
    public List<DashboardItem> findAll() {
        return List.of(
                new DashboardItem("module-1", "农机档案", "唯一编号、二维码、照片和状态筛选", "运行中", 92),
                new DashboardItem("module-2", "任务调度", "推荐空闲农机和驾驶员并支持派单", "运行中", 90),
                new DashboardItem("module-3", "轨迹地图", "实时位置、历史轨迹和地块边界", "运行中", 88),
                new DashboardItem("module-4", "作业统计", "日报、月报、油耗成本和面积统计", "运行中", 91),
                new DashboardItem("module-5", "保养提醒", "按工时和日历周期生成预警", "运行中", 87),
                new DashboardItem("module-6", "驾驶员", "证照、排班、评价和历史作业量", "运行中", 89),
                new DashboardItem("module-7", "调度看板", "待办、空闲、作业中和七日趋势", "运行中", 93));
    }

    // ---- 农机 ----
    private static final RowMapper<Machine> MACHINE_MAPPER = (rs, i) -> new Machine(
            String.valueOf(rs.getLong("id")), rs.getString("code"), rs.getString("name"),
            rs.getString("model"), rs.getString("purchased_at"), rs.getInt("horsepower"),
            rs.getString("field_name"), rs.getString("status"), rs.getString("qr_code"),
            rs.getString("photo_url"), rs.getDouble("work_hours"), rs.getString("current_task"));

    public List<Machine> machines() {
        return jdbc.query("SELECT * FROM machines ORDER BY code", MACHINE_MAPPER);
    }

    public List<Machine> machinesByStatus(String status) {
        return jdbc.query("SELECT * FROM machines WHERE status = ? ORDER BY code", MACHINE_MAPPER, status);
    }

    // ---- 驾驶员 ----
    private static final RowMapper<Driver> DRIVER_MAPPER = (rs, i) -> new Driver(
            String.valueOf(rs.getLong("id")), rs.getString("name"), rs.getString("license_no"),
            rs.getString("phone"), rs.getString("shift_name"), rs.getString("rest_day"),
            rs.getDouble("month_area_mu"), rs.getDouble("rating"), rs.getString("status"));

    public List<Driver> drivers() {
        return jdbc.query("SELECT * FROM drivers ORDER BY code", DRIVER_MAPPER);
    }

    public List<Driver> availableDrivers() {
        return jdbc.query("SELECT * FROM drivers WHERE status <> '休息' ORDER BY rating DESC", DRIVER_MAPPER);
    }

    // ---- 任务 ----
    private static final DateTimeFormatter SQL_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final RowMapper<FarmTask> TASK_MAPPER = (rs, i) -> {
        LocalDateTime ws = rs.getTimestamp("window_start").toLocalDateTime();
        LocalDateTime we = rs.getTimestamp("window_end").toLocalDateTime();
        String planned = ws.format(DISPLAY) + " ~ " + we.format(DISPLAY);
        return new FarmTask(
                String.valueOf(rs.getLong("id")), rs.getString("task_type"), rs.getString("field_name"),
                rs.getDouble("area_mu"), rs.getDouble("estimated_hours"), rs.getString("status"),
                rs.getString("priority"), rs.getString("machine_code"), rs.getString("driver_name"),
                ws.format(SQL_DT), we.format(SQL_DT), planned);
    };

    public List<FarmTask> tasks() {
        return jdbc.query("SELECT * FROM farm_tasks ORDER BY window_start", TASK_MAPPER);
    }

    /**
     * 按日期（时间窗当天）与地块筛选待派单任务，供批量方案选取。date/field 可空表示不限定。
     * 仅返回待派单，避免把已派单/作业中任务卷入批量方案。
     */
    public List<FarmTask> pendingTasksByFilter(String date, String field) {
        StringBuilder sql = new StringBuilder(
                "SELECT * FROM farm_tasks WHERE status = '待派单'");
        List<Object> args = new ArrayList<>();
        if (date != null && !date.isBlank()) {
            sql.append(" AND DATE(window_start) = ?");
            args.add(date);
        }
        if (field != null && !field.isBlank()) {
            sql.append(" AND field_name = ?");
            args.add(field);
        }
        sql.append(" ORDER BY window_start");
        return jdbc.query(sql.toString(), TASK_MAPPER, args.toArray());
    }

    public FarmTask findTask(long id) {
        List<FarmTask> list = jdbc.query("SELECT * FROM farm_tasks WHERE id = ?", TASK_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 以行锁读取任务，串行化同一任务上的并发调度操作。必须在事务内调用。 */
    public FarmTask lockTask(long id) {
        List<FarmTask> list = jdbc.query("SELECT * FROM farm_tasks WHERE id = ? FOR UPDATE", TASK_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 锁定农机与驾驶员资源行，串行化跨任务对同一资源的并发竞争。必须在事务内调用。 */
    public void lockResources(String machineCode, String driverName) {
        if (machineCode != null) {
            jdbc.queryForList("SELECT id FROM machines WHERE code = ? FOR UPDATE", machineCode);
        }
        if (driverName != null) {
            jdbc.queryForList("SELECT id FROM drivers WHERE name = ? FOR UPDATE", driverName);
        }
    }

    /**
     * 按全局一致顺序锁定多个资源行（先所有农机、后所有驾驶员，各自去重并升序），
     * 使任意并发事务对同一批资源以相同顺序加锁，从根本上消除“交换资源”场景的死锁。必须在事务内调用。
     */
    public void lockResourcesOrdered(java.util.Collection<String> machineCodes,
                                     java.util.Collection<String> driverNames) {
        machineCodes.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .forEach(code -> jdbc.queryForList("SELECT id FROM machines WHERE code = ? FOR UPDATE", code));
        driverNames.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .forEach(name -> jdbc.queryForList("SELECT id FROM drivers WHERE name = ? FOR UPDATE", name));
    }

    public Machine findMachineByCode(String code) {
        List<Machine> list = jdbc.query("SELECT * FROM machines WHERE code = ?", MACHINE_MAPPER, code);
        return list.isEmpty() ? null : list.get(0);
    }

    public Driver findDriverByName(String name) {
        List<Driver> list = jdbc.query("SELECT * FROM drivers WHERE name = ?", DRIVER_MAPPER, name);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 该农机是否仍有其它有效占用（已派单/作业中）任务，排除指定任务。 */
    public boolean machineHasOtherActiveTask(String machineCode, long excludeTaskId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code = ? AND id <> ? AND status IN ('已派单','作业中')",
                Integer.class, machineCode, excludeTaskId);
        return n != null && n > 0;
    }

    /** 该农机是否仍有其它作业中任务，排除指定任务。 */
    public boolean machineHasOtherWorkingTask(String machineCode, long excludeTaskId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code = ? AND id <> ? AND status = '作业中'",
                Integer.class, machineCode, excludeTaskId);
        return n != null && n > 0;
    }

    public boolean driverHasOtherActiveTask(String driverName, long excludeTaskId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE driver_name = ? AND id <> ? AND status IN ('已派单','作业中')",
                Integer.class, driverName, excludeTaskId);
        return n != null && n > 0;
    }

    public long insertTask(String type, String field, double areaMu, double hours, String status,
                           String priority, LocalDateTime start, LocalDateTime end) {
        jdbc.update("INSERT INTO farm_tasks(task_type, field_name, area_mu, estimated_hours, status, priority, window_start, window_end) "
                        + "VALUES (?,?,?,?,?,?,?,?)",
                type, field, areaMu, hours, status, priority, start, end);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return id == null ? 0 : id;
    }

    public void updateTaskBasics(long id, String type, String field, double areaMu, double hours,
                                 String priority, LocalDateTime start, LocalDateTime end) {
        jdbc.update("UPDATE farm_tasks SET task_type=?, field_name=?, area_mu=?, estimated_hours=?, priority=?, window_start=?, window_end=? WHERE id=?",
                type, field, areaMu, hours, priority, start, end, id);
    }

    public void updateTaskAssignment(long id, String status, String machineCode, String driverName) {
        jdbc.update("UPDATE farm_tasks SET status=?, machine_code=?, driver_name=? WHERE id=?",
                status, machineCode, driverName, id);
    }

    public void updateTaskStatus(long id, String status) {
        jdbc.update("UPDATE farm_tasks SET status=? WHERE id=?", status, id);
    }

    /**
     * 查询指定资源（农机或驾驶员）在给定时间窗内、处于占用态（已派单/作业中）的冲突任务数，排除自身。
     * 采用普通当前读（READ COMMITTED）：互斥由派单事务预先持有的资源行锁保证，
     * 因此这里无需对 farm_tasks 加 FOR UPDATE——避免与其它事务的任务行锁形成交换死锁。
     */
    public int countMachineConflicts(String machineCode, LocalDateTime start, LocalDateTime end, long excludeId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code=? AND id<>? "
                        + "AND status IN ('已派单','作业中') AND window_start < ? AND ? < window_end",
                Integer.class, machineCode, excludeId, end, start);
        return n == null ? 0 : n;
    }

    public int countDriverConflicts(String driverName, LocalDateTime start, LocalDateTime end, long excludeId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE driver_name=? AND id<>? "
                        + "AND status IN ('已派单','作业中') AND window_start < ? AND ? < window_end",
                Integer.class, driverName, excludeId, end, start);
        return n == null ? 0 : n;
    }

    /**
     * 农机当前是否被占用（用于当前资源状态与看板）：
     * 有作业中任务，或有已派单任务且其时间窗覆盖当前时刻。
     * 未来的已派单预约（窗口尚未到）不算当前占用，避免污染当前状态与看板。
     */
    public boolean machineOccupiedNow(String machineCode, LocalDateTime now) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code=? AND ("
                        + "status='作业中' OR (status='已派单' AND window_start <= ? AND ? < window_end))",
                Integer.class, machineCode, now, now);
        return n != null && n > 0;
    }

    public boolean driverOccupiedNow(String driverName, LocalDateTime now) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE driver_name=? AND ("
                        + "status='作业中' OR (status='已派单' AND window_start <= ? AND ? < window_end))",
                Integer.class, driverName, now, now);
        return n != null && n > 0;
    }

    public void setMachineStatus(String machineCode, String status, String currentTask) {
        if (machineCode == null) {
            return;
        }
        jdbc.update("UPDATE machines SET status=?, current_task=? WHERE code=?", status, currentTask, machineCode);
    }

    public void setDriverStatus(String driverName, String status) {
        if (driverName == null) {
            return;
        }
        jdbc.update("UPDATE drivers SET status=? WHERE name=?", status, driverName);
    }

    // ---- 调度日志 / 历史 ----
    private static final RowMapper<DispatchLog> LOG_MAPPER = (rs, i) -> new DispatchLog(
            String.valueOf(rs.getLong("id")), String.valueOf(rs.getLong("task_id")), rs.getString("action"),
            rs.getString("from_status"), rs.getString("to_status"), rs.getString("machine_code"),
            rs.getString("driver_name"),
            rs.getTimestamp("window_start") == null ? null : rs.getTimestamp("window_start").toLocalDateTime().format(SQL_DT),
            rs.getTimestamp("window_end") == null ? null : rs.getTimestamp("window_end").toLocalDateTime().format(SQL_DT),
            rs.getString("detail"),
            rs.getTimestamp("created_at").toLocalDateTime().format(SQL_DT));

    public void insertLog(long taskId, String action, String from, String to, String machineCode,
                          String driverName, LocalDateTime start, LocalDateTime end,
                          String idempotencyKey, String detail) {
        jdbc.update("INSERT INTO dispatch_logs(task_id, action, from_status, to_status, machine_code, driver_name, window_start, window_end, idempotency_key, detail) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?)",
                taskId, action, from, to, machineCode, driverName, start, end, idempotencyKey, detail);
    }

    public DispatchLog findLogByKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        List<DispatchLog> list = jdbc.query("SELECT * FROM dispatch_logs WHERE idempotency_key = ?", LOG_MAPPER, idempotencyKey);
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 按幂等作用域 (task_id, action, idempotency_key) 查找历史记录。
     * 幂等键仅在“同一任务 + 同一动作”内唯一，不同任务或动作可复用同键。
     */
    public DispatchLog findLogByScope(long taskId, String action, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        List<DispatchLog> list = jdbc.query(
                "SELECT * FROM dispatch_logs WHERE task_id = ? AND action = ? AND idempotency_key = ?",
                LOG_MAPPER, taskId, action, idempotencyKey);
        return list.isEmpty() ? null : list.get(0);
    }

    public int countMachineActiveTasks(String machineCode) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code = ? AND status IN ('已派单','作业中')",
                Integer.class, machineCode);
        return n == null ? 0 : n;
    }

    public List<DispatchLog> logsByTask(long taskId) {
        return jdbc.query("SELECT * FROM dispatch_logs WHERE task_id = ? ORDER BY id DESC", LOG_MAPPER, taskId);
    }

    public List<DispatchLog> allLogs() {
        return jdbc.query("SELECT * FROM dispatch_logs ORDER BY id DESC LIMIT 200", LOG_MAPPER);
    }

    // ---- 轨迹 ----
    public List<TrackPoint> tracks() {
        return jdbc.query("SELECT * FROM track_points ORDER BY id",
                (rs, i) -> new TrackPoint(rs.getString("machine_code"), rs.getString("task_type"),
                        rs.getString("captured_at"), rs.getDouble("longitude"), rs.getDouble("latitude"),
                        rs.getDouble("speed"), rs.getString("field_boundary")));
    }

    // ---- 作业记录 ----
    public List<WorkRecord> records() {
        return jdbc.query("SELECT * FROM work_records ORDER BY work_date DESC",
                (rs, i) -> new WorkRecord(String.valueOf(rs.getLong("id")), rs.getString("machine_code"),
                        rs.getString("driver_name"), rs.getString("work_date"), rs.getString("task_type"),
                        rs.getDouble("actual_hours"), rs.getDouble("fuel_liters"), rs.getDouble("area_mu"),
                        rs.getDouble("fuel_cost")));
    }

    // ---- 保养提醒 ----
    public List<MaintenanceReminder> reminders() {
        return jdbc.query("SELECT * FROM maintenance_reminders ORDER BY due_date",
                (rs, i) -> new MaintenanceReminder(String.valueOf(rs.getLong("id")), rs.getString("machine_code"),
                        rs.getString("title"), rs.getString("due_date"), rs.getInt("remaining_hours"),
                        rs.getString("level_name"), rs.getString("last_service_record")));
    }

    // ---- 看板聚合 ----
    public DispatchBoard board() {
        Integer todos = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE status IN ('待派单','已派单')", Integer.class);
        Integer idle = jdbc.queryForObject(
                "SELECT COUNT(*) FROM machines WHERE status = '空闲'", Integer.class);
        List<String> working = jdbc.query(
                "SELECT code, current_task FROM machines WHERE status = '作业中' ORDER BY code",
                (rs, i) -> rs.getString("code") + " " + rs.getString("current_task"));
        List<String> due = jdbc.query(
                "SELECT machine_code, title FROM maintenance_reminders WHERE level_name IN ('warning','danger') ORDER BY due_date",
                (rs, i) -> rs.getString("machine_code") + " " + rs.getString("title"));

        // 近 7 日作业量（亩），按日聚合，无数据补 0
        List<Integer> areas = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int d = 6; d >= 0; d--) {
            LocalDateTime day = LocalDateTime.now().minusDays(d);
            String date = day.toLocalDate().toString();
            Double sum = jdbc.queryForObject(
                    "SELECT COALESCE(SUM(area_mu),0) FROM work_records WHERE work_date = ?", Double.class, date);
            areas.add(sum == null ? 0 : (int) Math.round(sum));
            labels.add(day.format(DateTimeFormatter.ofPattern("M/d")));
        }
        return new DispatchBoard(
                todos == null ? 0 : todos,
                idle == null ? 0 : idle,
                working, due, areas, labels);
    }

    public Map<String, Object> stats() {
        Double area = jdbc.queryForObject("SELECT COALESCE(SUM(area_mu),0) FROM work_records", Double.class);
        Double hours = jdbc.queryForObject("SELECT COALESCE(SUM(actual_hours),0) FROM work_records", Double.class);
        Double fuel = jdbc.queryForObject("SELECT COALESCE(SUM(fuel_cost),0) FROM work_records", Double.class);
        return Map.of(
                "totalAreaMu", area == null ? 0 : area,
                "totalHours", hours == null ? 0 : hours,
                "fuelCost", fuel == null ? 0 : fuel);
    }

    // ==================== 批量调度方案 ====================
    private static final RowMapper<DispatchPlan> PLAN_MAPPER = (rs, i) -> new DispatchPlan(
            String.valueOf(rs.getLong("id")), rs.getString("title"), rs.getString("filter_date"),
            rs.getString("filter_field"), rs.getString("status"), rs.getInt("version"),
            rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toLocalDateTime().format(SQL_DT),
            rs.getString("fail_detail"),
            rs.getTimestamp("created_at").toLocalDateTime().format(SQL_DT),
            rs.getTimestamp("updated_at").toLocalDateTime().format(SQL_DT),
            List.of());

    private static final RowMapper<PlanItem> PLAN_ITEM_MAPPER = (rs, i) -> new PlanItem(
            String.valueOf(rs.getLong("pi_id")), String.valueOf(rs.getLong("plan_id")),
            String.valueOf(rs.getLong("task_id")), rs.getString("task_type"), rs.getString("field_name"),
            rs.getString("pi_machine"), rs.getString("pi_driver"), rs.getDouble("pi_hours"),
            rs.getTimestamp("window_start") == null ? null : rs.getTimestamp("window_start").toLocalDateTime().format(SQL_DT),
            rs.getTimestamp("window_end") == null ? null : rs.getTimestamp("window_end").toLocalDateTime().format(SQL_DT),
            rs.getString("preview_status"), rs.getString("conflict_reason"));

    public long insertPlan(String title, String filterDate, String filterField, LocalDateTime expiresAt) {
        jdbc.update("INSERT INTO dispatch_plans(title, filter_date, filter_field, status, version, expires_at) "
                        + "VALUES (?,?,?,'草稿',0,?)",
                title, filterDate, filterField, expiresAt);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return id == null ? 0 : id;
    }

    public DispatchPlan findPlan(long id) {
        List<DispatchPlan> list = jdbc.query("SELECT * FROM dispatch_plans WHERE id = ?", PLAN_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 以行锁读取方案，串行化同一方案上的并发提交/撤销。必须在事务内调用。 */
    public DispatchPlan lockPlan(long id) {
        List<DispatchPlan> list = jdbc.query("SELECT * FROM dispatch_plans WHERE id = ? FOR UPDATE", PLAN_MAPPER, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<DispatchPlan> allPlans() {
        return jdbc.query("SELECT * FROM dispatch_plans ORDER BY id DESC LIMIT 200", PLAN_MAPPER);
    }

    public List<PlanItem> planItems(long planId) {
        return jdbc.query(
                "SELECT pi.id AS pi_id, pi.plan_id, pi.task_id, pi.machine_code AS pi_machine, "
                        + "pi.driver_name AS pi_driver, pi.estimated_hours AS pi_hours, pi.preview_status, pi.conflict_reason, "
                        + "t.task_type, t.field_name, t.window_start, t.window_end "
                        + "FROM plan_items pi JOIN farm_tasks t ON t.id = pi.task_id "
                        + "WHERE pi.plan_id = ? ORDER BY pi.id",
                PLAN_ITEM_MAPPER, planId);
    }

    public void insertPlanItem(long planId, long taskId, String machineCode, String driverName, double hours) {
        jdbc.update("INSERT INTO plan_items(plan_id, task_id, machine_code, driver_name, estimated_hours, preview_status) "
                        + "VALUES (?,?,?,?,?,'pending')",
                planId, taskId, machineCode, driverName, hours);
    }

    public void updatePlanItemAssignment(long planId, long taskId, String machineCode, String driverName) {
        jdbc.update("UPDATE plan_items SET machine_code=?, driver_name=? WHERE plan_id=? AND task_id=?",
                machineCode, driverName, planId, taskId);
    }

    public void updatePlanItemPreview(long itemId, String previewStatus, String conflictReason) {
        jdbc.update("UPDATE plan_items SET preview_status=?, conflict_reason=? WHERE id=?",
                previewStatus, conflictReason, itemId);
    }

    /** 乐观并发：仅当 version 未变时推进方案状态与版本，返回受影响行数（0 表示已被并发修改）。 */
    public int updatePlanStatusWithVersion(long id, String newStatus, int expectedVersion, String failDetail, String commitKey) {
        return jdbc.update("UPDATE dispatch_plans SET status=?, version=version+1, fail_detail=?, commit_key=? "
                        + "WHERE id=? AND version=?",
                newStatus, failDetail == null ? "" : failDetail, commitKey, id, expectedVersion);
    }

    public void setPlanExpiry(long id, LocalDateTime expiresAt) {
        jdbc.update("UPDATE dispatch_plans SET expires_at=? WHERE id=?", expiresAt, id);
    }

    public DispatchPlan findPlanByCommitKey(String commitKey) {
        if (commitKey == null || commitKey.isBlank()) {
            return null;
        }
        List<DispatchPlan> list = jdbc.query("SELECT * FROM dispatch_plans WHERE commit_key = ?", PLAN_MAPPER, commitKey);
        return list.isEmpty() ? null : list.get(0);
    }
}
