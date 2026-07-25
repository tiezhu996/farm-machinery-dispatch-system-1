package com.example.cyfarmsched.migration;

import com.example.cyfarmsched.logger.AppLogger;
import org.slf4j.Logger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 运行期数据库迁移器。
 *
 * <p>设计目标：无论首次建库还是已有数据卷升级，都通过同一套“有序、幂等、逐版本事务化”的迁移脚本推进 schema，
 * 因此不依赖 MySQL 的 /docker-entrypoint-initdb.d 首次建库机制，也不混入任何演示数据。</p>
 *
 * <ul>
 *   <li>版本表 schema_version 记录已应用的版本号；</li>
 *   <li>每个版本在独立事务中执行，失败即回滚该版本并中止后续迁移（可恢复：修复后重启再迁移）；</li>
 *   <li>所有 DDL/DML 均写成幂等形式（IF NOT EXISTS / 先探测列再加列），旧卷原地加列建表并保留旧数据；</li>
 *   <li>每个版本的语句在“应用时”才生成（探测 information_schema），确保前序版本已建好表后再判断加列。</li>
 * </ul>
 */
@Component
public class SchemaMigrator {

    private static final Logger log = AppLogger.getLogger(SchemaMigrator.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    /**
     * 故障注入 seam（仅供集成测试）：在“应用某版本、执行到第 stepIndex 条语句之前”被调用，
     * 测试可据此抛异常，模拟真实迁移步骤中途故障。默认无操作。
     */
    private java.util.function.ObjIntConsumer<Integer> faultInjector = (version, step) -> { };

    public SchemaMigrator(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** 设置故障注入器（version, stepIndex）；返回 this 便于链式调用。仅测试使用。 */
    public SchemaMigrator withFaultInjector(java.util.function.ObjIntConsumer<Integer> injector) {
        this.faultInjector = injector == null ? (v, s) -> { } : injector;
        return this;
    }

    /** 迁移步骤：statements 为惰性生成器，在应用该版本时才探测 DB 并产出语句。 */
    private record Migration(int version, String description, Supplier<List<String>> statements) {
    }

    private List<Migration> migrations() {
        List<Migration> list = new ArrayList<>();

        // V1：基线 schema（首次建库或旧库缺表时补齐；全部 IF NOT EXISTS，保留已有数据）
        list.add(new Migration(1, "baseline schema", () -> List.of(
                """
                CREATE TABLE IF NOT EXISTS machines (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  code VARCHAR(40) NOT NULL UNIQUE,
                  name VARCHAR(120) NOT NULL,
                  model VARCHAR(80) NOT NULL,
                  horsepower INT NOT NULL,
                  field_name VARCHAR(120) NOT NULL,
                  status VARCHAR(40) NOT NULL,
                  qr_code VARCHAR(120) NOT NULL,
                  work_hours DECIMAL(10,2) NOT NULL DEFAULT 0,
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )""",
                """
                CREATE TABLE IF NOT EXISTS drivers (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  name VARCHAR(80) NOT NULL,
                  license_no VARCHAR(80) NOT NULL,
                  phone VARCHAR(40) NOT NULL,
                  shift_name VARCHAR(40) NOT NULL,
                  rest_day VARCHAR(40) NOT NULL,
                  rating DECIMAL(3,2) NOT NULL DEFAULT 5
                )""",
                """
                CREATE TABLE IF NOT EXISTS farm_tasks (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  task_type VARCHAR(40) NOT NULL,
                  field_name VARCHAR(120) NOT NULL,
                  area_mu DECIMAL(10,2) NOT NULL,
                  estimated_hours DECIMAL(10,2) NOT NULL,
                  status VARCHAR(40) NOT NULL,
                  recommended_machine VARCHAR(40),
                  recommended_driver VARCHAR(80)
                )""",
                """
                CREATE TABLE IF NOT EXISTS work_records (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  machine_code VARCHAR(40) NOT NULL,
                  driver_name VARCHAR(80) NOT NULL,
                  work_date DATE NOT NULL,
                  task_type VARCHAR(40) NOT NULL,
                  actual_hours DECIMAL(10,2) NOT NULL,
                  fuel_liters DECIMAL(10,2) NOT NULL,
                  area_mu DECIMAL(10,2) NOT NULL
                )""",
                """
                CREATE TABLE IF NOT EXISTS maintenance_reminders (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  machine_code VARCHAR(40) NOT NULL,
                  title VARCHAR(160) NOT NULL,
                  due_date DATE NOT NULL,
                  remaining_hours INT NOT NULL,
                  level_name VARCHAR(40) NOT NULL
                )""")));

        // V2：农机档案扩展列（旧库原地加列并回填，保留 code/name 等旧数据）
        list.add(new Migration(2, "machines extra columns", () -> {
            List<String> s = new ArrayList<>();
            s.addAll(addColumn("machines", "purchased_at", "VARCHAR(40) NOT NULL DEFAULT ''"));
            s.addAll(addColumn("machines", "photo_url", "VARCHAR(200) NOT NULL DEFAULT ''"));
            s.addAll(addColumn("machines", "current_task", "VARCHAR(120) NOT NULL DEFAULT ''"));
            return s;
        }));

        // V3：驾驶员扩展列（含唯一 code、月作业量、状态）
        list.add(new Migration(3, "drivers extra columns", () -> {
            List<String> s = new ArrayList<>();
            s.addAll(addColumn("drivers", "code", "VARCHAR(40) NOT NULL DEFAULT ''"));
            s.addAll(addColumn("drivers", "month_area_mu", "DECIMAL(10,2) NOT NULL DEFAULT 0"));
            s.addAll(addColumn("drivers", "status", "VARCHAR(40) NOT NULL DEFAULT '可派单'"));
            s.add("UPDATE drivers SET code = CONCAT('DR-', LPAD(id, 3, '0')) WHERE code IS NULL OR code = ''");
            s.addAll(addUniqueIndex("drivers", "uk_drivers_code", "code"));
            return s;
        }));

        // V4：任务时间窗、指派、优先级、审计时间（旧库回填时间窗与状态）
        list.add(new Migration(4, "farm_tasks dispatch columns", () -> {
            List<String> s = new ArrayList<>();
            s.addAll(addColumn("farm_tasks", "priority", "VARCHAR(20) NOT NULL DEFAULT '中'"));
            s.addAll(addColumn("farm_tasks", "machine_code", "VARCHAR(40)"));
            s.addAll(addColumn("farm_tasks", "driver_name", "VARCHAR(80)"));
            s.addAll(addColumn("farm_tasks", "window_start", "DATETIME NULL"));
            s.addAll(addColumn("farm_tasks", "window_end", "DATETIME NULL"));
            s.addAll(addColumn("farm_tasks", "created_at", "TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP"));
            s.addAll(addColumn("farm_tasks", "updated_at", "TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP"));
            // 旧库回填：迁移旧的 recommended_* 到指派列（仅当列存在且为空）
            if (columnExists("farm_tasks", "recommended_machine")) {
                s.add("UPDATE farm_tasks SET machine_code = recommended_machine WHERE machine_code IS NULL AND recommended_machine IS NOT NULL");
            }
            if (columnExists("farm_tasks", "recommended_driver")) {
                s.add("UPDATE farm_tasks SET driver_name = recommended_driver WHERE driver_name IS NULL AND recommended_driver IS NOT NULL");
            }
            // 旧库回填：缺失时间窗的任务给占位当日窗口，保证语义
            s.add("UPDATE farm_tasks SET window_start = COALESCE(window_start, CURRENT_TIMESTAMP), "
                    + "window_end = COALESCE(window_end, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 4 HOUR)) "
                    + "WHERE window_start IS NULL OR window_end IS NULL");
            // 旧库回填：把历史遗留状态归一到五态
            s.add("UPDATE farm_tasks SET status = '待派单' WHERE status IS NULL OR status NOT IN "
                    + "('待派单','已派单','作业中','已完成','已取消')");
            s.addAll(addIndex("farm_tasks", "idx_tasks_machine_window", "machine_code, window_start, window_end"));
            s.addAll(addIndex("farm_tasks", "idx_tasks_driver_window", "driver_name, window_start, window_end"));
            return s;
        }));

        // V5：调度日志/历史 + 幂等键（唯一）
        list.add(new Migration(5, "dispatch_logs", () -> List.of(
                """
                CREATE TABLE IF NOT EXISTS dispatch_logs (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  task_id BIGINT NOT NULL,
                  action VARCHAR(20) NOT NULL,
                  from_status VARCHAR(40),
                  to_status VARCHAR(40),
                  machine_code VARCHAR(40),
                  driver_name VARCHAR(80),
                  window_start DATETIME,
                  window_end DATETIME,
                  idempotency_key VARCHAR(80) UNIQUE,
                  detail VARCHAR(255) NOT NULL DEFAULT '',
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_logs_task (task_id, id)
                )""")));

        // V6：轨迹点
        list.add(new Migration(6, "track_points", () -> List.of(
                """
                CREATE TABLE IF NOT EXISTS track_points (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  machine_code VARCHAR(40) NOT NULL,
                  task_type VARCHAR(40) NOT NULL,
                  captured_at VARCHAR(40) NOT NULL,
                  longitude DECIMAL(10,6) NOT NULL,
                  latitude DECIMAL(10,6) NOT NULL,
                  speed DECIMAL(6,2) NOT NULL,
                  field_boundary VARCHAR(120) NOT NULL
                )""")));

        // V7：作业记录油耗成本列
        list.add(new Migration(7, "work_records fuel_cost",
                () -> new ArrayList<>(addColumn("work_records", "fuel_cost", "DECIMAL(10,2) NOT NULL DEFAULT 0"))));

        // V8：保养提醒最近保养记录列
        list.add(new Migration(8, "maintenance last_service_record",
                () -> new ArrayList<>(addColumn("maintenance_reminders", "last_service_record", "VARCHAR(160) NOT NULL DEFAULT ''"))));

        // V9：幂等键作用域从“全局唯一”改为 (task_id, action, idempotency_key) 复合唯一，
        //     允许不同任务或不同动作复用同一幂等键，仅同作用域并发去重。
        list.add(new Migration(9, "idempotency key scoped unique", () -> {
            List<String> s = new ArrayList<>();
            // 删除旧的全局唯一约束（列级 UNIQUE 在 MySQL 上生成同名索引 idempotency_key）
            s.addAll(dropIndex("dispatch_logs", "idempotency_key"));
            // 建立按作用域的复合唯一索引（NULL 幂等键不参与唯一性约束，MySQL 允许多个 NULL）
            s.addAll(addUniqueIndex("dispatch_logs", "uk_logs_scope", "task_id, action, idempotency_key"));
            return s;
        }));

        // V10：批量调度方案（草稿→提交/失败/撤销，生命周期独立于任务五态）
        list.add(new Migration(10, "dispatch_plans and plan_items", () -> {
            List<String> s = new ArrayList<>();
            s.add("""
                CREATE TABLE IF NOT EXISTS dispatch_plans (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  title VARCHAR(120) NOT NULL DEFAULT '',
                  filter_date VARCHAR(20),
                  filter_field VARCHAR(120),
                  -- 方案状态：草稿 / 已提交 / 已失败 / 已撤销
                  status VARCHAR(20) NOT NULL DEFAULT '草稿',
                  version INT NOT NULL DEFAULT 0,
                  expires_at DATETIME,
                  fail_detail VARCHAR(500) NOT NULL DEFAULT '',
                  commit_key VARCHAR(80),
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_plan_commit_key (commit_key)
                )""");
            s.add("""
                CREATE TABLE IF NOT EXISTS plan_items (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  plan_id BIGINT NOT NULL,
                  task_id BIGINT NOT NULL,
                  machine_code VARCHAR(40),
                  driver_name VARCHAR(80),
                  estimated_hours DECIMAL(10,2) NOT NULL DEFAULT 0,
                  -- 预演结论：ok / conflict / pending
                  preview_status VARCHAR(20) NOT NULL DEFAULT 'pending',
                  conflict_reason VARCHAR(255) NOT NULL DEFAULT '',
                  KEY idx_plan_items_plan (plan_id),
                  UNIQUE KEY uk_plan_item_task (plan_id, task_id)
                )""");
            return s;
        }));

        return list;
    }

    /** 执行迁移。启动即调用；已应用版本跳过；遇错回滚当前版本并抛出以中止启动（可恢复）。 */
    public void migrate() {
        ensureVersionTable();
        int current = currentVersion();
        log.info("schema migration start, current version = {}", current);
        for (Migration m : migrations()) {
            if (m.version() <= current) {
                continue;
            }
            applyOne(m);
        }
        log.info("schema migration done, version = {}", currentVersion());
    }

    private void applyOne(Migration m) {
        try {
            tx.executeWithoutResult(status -> {
                List<String> statements = m.statements().get();
                for (int i = 0; i < statements.size(); i++) {
                    faultInjector.accept(m.version(), i); // 故障注入点：可在任意语句前抛错
                    jdbc.execute(statements.get(i));
                }
                jdbc.update("INSERT INTO schema_version(version, description) VALUES (?, ?)",
                        m.version(), m.description());
            });
            log.info("applied migration V{} - {}", m.version(), m.description());
        } catch (RuntimeException e) {
            // 事务已回滚该版本；中止后续迁移，保留可恢复状态
            log.error("migration V{} failed and rolled back: {}", m.version(), e.getMessage());
            throw new IllegalStateException("数据库迁移 V" + m.version() + " 失败，已回滚：" + e.getMessage(), e);
        }
    }

    private void ensureVersionTable() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS schema_version (
                  version INT PRIMARY KEY,
                  description VARCHAR(160) NOT NULL,
                  applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )""");
    }

    private int currentVersion() {
        Integer v = jdbc.queryForObject("SELECT COALESCE(MAX(version), 0) FROM schema_version", Integer.class);
        return v == null ? 0 : v;
    }

    // ---- 幂等 DDL 辅助（基于 information_schema 探测，避免重复执行报错）----
    private boolean columnExists(String table, String column) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND column_name = ?",
                Integer.class, table, column);
        return n != null && n > 0;
    }

    private boolean indexExists(String table, String indexName) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND index_name = ?",
                Integer.class, table, indexName);
        return n != null && n > 0;
    }

    private boolean tableExists(String table) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?",
                Integer.class, table);
        return n != null && n > 0;
    }

    private List<String> addColumn(String table, String column, String definition) {
        if (!tableExists(table) || columnExists(table, column)) {
            return List.of();
        }
        return List.of("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
    }

    private List<String> addIndex(String table, String indexName, String columns) {
        if (!tableExists(table) || indexExists(table, indexName)) {
            return List.of();
        }
        return List.of("CREATE INDEX " + indexName + " ON " + table + " (" + columns + ")");
    }

    private List<String> addUniqueIndex(String table, String indexName, String columns) {
        if (!tableExists(table) || indexExists(table, indexName)) {
            return List.of();
        }
        return List.of("CREATE UNIQUE INDEX " + indexName + " ON " + table + " (" + columns + ")");
    }

    private List<String> dropIndex(String table, String indexName) {
        if (!tableExists(table) || !indexExists(table, indexName)) {
            return List.of();
        }
        return List.of("DROP INDEX " + indexName + " ON " + table);
    }
}
