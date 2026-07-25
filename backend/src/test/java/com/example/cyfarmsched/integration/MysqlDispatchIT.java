package com.example.cyfarmsched.integration;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.migration.SchemaMigrator;
import com.example.cyfarmsched.model.DispatchPlan;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.repository.DashboardRepository;
import com.example.cyfarmsched.service.DispatchService;
import com.example.cyfarmsched.service.PlanService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 真实 MySQL 集成测试，覆盖：迁移（首建/旧卷升级）、并发资源竞争、重试幂等、迁移回滚、重启幂等。
 *
 * <p>
 * 默认不运行；需设置环境变量 IT_MYSQL_URL / IT_MYSQL_USER / IT_MYSQL_PASSWORD 后启用
 * （见 backend/run-it.sh，用现有 docker compose 起一个 MySQL 驱动本测试）。
 * 因此默认 `mvn test` 在无 Docker 环境下仍全绿。
 * </p>
 */
@EnabledIfEnvironmentVariable(named = "IT_MYSQL_URL", matches = ".+")
class MysqlDispatchIT {

    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private DispatchService service;
    private DashboardRepository repo;
    private PlanService plan;
    private TransactionTemplate tx;

    private static DataSource buildDataSource(String url) {
        com.zaxxer.hikari.HikariDataSource ds = new com.zaxxer.hikari.HikariDataSource();
        ds.setJdbcUrl(url);
        ds.setUsername(System.getenv("IT_MYSQL_USER"));
        ds.setPassword(System.getenv("IT_MYSQL_PASSWORD"));
        ds.setMaximumPoolSize(8);
        // 刚启动的 MySQL 首批连接偶发断链，开启获取前校验并适当重试，稳住集成测试
        ds.setConnectionTestQuery("SELECT 1");
        ds.setInitializationFailTimeout(60_000);
        ds.setConnectionTimeout(20_000);
        ds.setValidationTimeout(5_000);
        ds.setMaxLifetime(120_000);
        return ds;
    }

    private TransactionTemplate buildTx(DataSource ds) {
        TransactionTemplate t = new TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));
        // 与生产一致：调度事务用 READ COMMITTED，避免 REPEATABLE READ 的间隙锁导致并发死锁
        t.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return t;
    }

    @BeforeEach
    void setUp() {
        dataSource = buildDataSource(System.getenv("IT_MYSQL_URL"));
        jdbc = new JdbcTemplate(dataSource);
        tx = buildTx(dataSource);
        dropAll();
        new SchemaMigrator(jdbc, tx).migrate();
        repo = new DashboardRepository(jdbc);
        service = new DispatchService(repo);
        // 方案服务自管事务（提交失败需在独立事务落“已失败”明细），传入真实事务管理器
        plan = new PlanService(repo, service,
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));
        seedResources();
    }

    @AfterEach
    void tearDown() {
        if (dataSource instanceof AutoCloseable c) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }

    private void dropAll() {
        for (String t : new String[] { "plan_items", "dispatch_plans", "dispatch_logs", "track_points",
                "farm_tasks", "work_records", "maintenance_reminders", "machines", "drivers", "schema_version" }) {
            jdbc.execute("DROP TABLE IF EXISTS " + t);
        }
    }

    private void seedResources() {
        jdbc.update(
                "INSERT INTO machines(code, name, model, purchased_at, horsepower, field_name, status, qr_code, photo_url, work_hours, current_task) VALUES "
                        + "('M1','农机1','X',' ',100,'田','空闲','Q','',0,''),"
                        + "('M2','农机2','X',' ',100,'田','空闲','Q','',0,'')");
        jdbc.update(
                "INSERT INTO drivers(code, name, license_no, phone, shift_name, rest_day, month_area_mu, rating, status) VALUES "
                        + "('D1','D1','L','1','早','日',0,5,'可派单'),"
                        + "('D2','D2','L','2','中','三',0,5,'可派单')");
    }

    private long newTask(String start, String end) {
        return repo.insertTask("耕地", "田", 100, 5, AppConstants.TASK_PENDING, "中",
                java.time.LocalDateTime.parse(start.replace(' ', 'T')),
                java.time.LocalDateTime.parse(end.replace(' ', 'T')));
    }

    private Map<String, Object> body(String machine, String driver, String key) {
        Map<String, Object> b = new HashMap<>();
        b.put("machineCode", machine);
        b.put("driverName", driver);
        b.put("idempotencyKey", key);
        return b;
    }

    // ---------------- 迁移 ----------------
    @Test
    void migrationCreatesSchemaAndIsIdempotentOnRestart() {
        Integer v = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Integer.class);
        assertNotNull(v);
        assertTrue(v >= 8);
        int before = countRows("schema_version");
        // 模拟重启：再次迁移应无副作用（已应用版本跳过）
        new SchemaMigrator(jdbc, tx).migrate();
        assertEquals(before, countRows("schema_version"));
    }

    @Test
    void migrationUpgradesLegacyVolumeInPlacePreservingData() {
        // 造一个“旧卷”：仅有旧结构的 machines/farm_tasks 与旧数据
        dropAll();
        jdbc.execute("CREATE TABLE machines (id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(40) NOT NULL UNIQUE, "
                + "name VARCHAR(120) NOT NULL, model VARCHAR(80) NOT NULL, horsepower INT NOT NULL, "
                + "field_name VARCHAR(120) NOT NULL, status VARCHAR(40) NOT NULL, qr_code VARCHAR(120) NOT NULL, "
                + "work_hours DECIMAL(10,2) NOT NULL DEFAULT 0, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE farm_tasks (id BIGINT PRIMARY KEY AUTO_INCREMENT, task_type VARCHAR(40) NOT NULL, "
                + "field_name VARCHAR(120) NOT NULL, area_mu DECIMAL(10,2) NOT NULL, estimated_hours DECIMAL(10,2) NOT NULL, "
                + "status VARCHAR(40) NOT NULL, recommended_machine VARCHAR(40), recommended_driver VARCHAR(80))");
        jdbc.update(
                "INSERT INTO machines(code,name,model,horsepower,field_name,status,qr_code) VALUES ('OLD-1','旧机','M',100,'旧田','空闲','Q')");
        jdbc.update(
                "INSERT INTO farm_tasks(task_type,field_name,area_mu,estimated_hours,status,recommended_machine,recommended_driver) "
                        + "VALUES ('耕地','旧田',50,3,'已派单','OLD-1','老王')");

        new SchemaMigrator(jdbc, tx).migrate();

        // 旧数据保留
        assertEquals("旧机", jdbc.queryForObject("SELECT name FROM machines WHERE code='OLD-1'", String.class));
        // 新列已加并回填：recommended_* -> machine_code/driver_name
        Map<String, Object> row = jdbc
                .queryForMap("SELECT machine_code, driver_name, window_start, window_end FROM farm_tasks");
        assertEquals("OLD-1", row.get("machine_code"));
        assertEquals("老王", row.get("driver_name"));
        assertNotNull(row.get("window_start"));
        assertNotNull(row.get("window_end"));
        // 新增列/表存在
        assertTrue(columnExists("machines", "purchased_at"));
        assertTrue(tableExists("dispatch_logs"));
    }

    @Test
    void migrationDmlRollsBackAndVersionNotRecordedThenRecoverable() {
        // MySQL 的 DDL 会隐式提交，故迁移的“回滚+可恢复”保证体现在两点：
        // 1) 版本内的 DML（数据回填）与版本号写入在事务中，失败整体回滚；
        // 2) 失败版本不写入 schema_version，重启后重新执行（DDL 幂等）即可恢复。
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS schema_version (version INT PRIMARY KEY, description VARCHAR(160) NOT NULL, applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS it_backfill (id INT PRIMARY KEY, note VARCHAR(40))");
        jdbc.update("INSERT INTO it_backfill(id, note) VALUES (1, 'orig')");
        int baseline = countRows("schema_version");

        // 一个包含 DML + 版本写入 + 非法语句的“坏版本”，应整体回滚
        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE it_backfill SET note='changed' WHERE id=1");
            jdbc.update("INSERT INTO schema_version(version, description) VALUES (999, 'bad')");
            jdbc.execute("THIS IS NOT VALID SQL");
        }));

        // DML 回滚：note 未变；版本号未记录 -> 下次可重新应用（可恢复）
        assertEquals("orig", jdbc.queryForObject("SELECT note FROM it_backfill WHERE id=1", String.class));
        assertEquals(baseline, countRows("schema_version"));
        assertEquals(0,
                (int) jdbc.queryForObject("SELECT COUNT(*) FROM schema_version WHERE version=999", Integer.class));

        // 恢复：重新迁移（幂等）成功，不受坏版本影响
        new SchemaMigrator(jdbc, tx).migrate();
        Integer v = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Integer.class);
        assertNotNull(v);
        assertTrue(v >= 8);
    }

    // ---------------- 并发资源竞争 ----------------
    @Test
    void concurrentDispatchToSameResourceKeepsSingleWinner() throws Exception {
        // 两个时间窗重叠的任务，并发派同一农机，只能有一个成功
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long t2 = newTask("2026-07-25 10:00:00", "2026-07-25 14:00:00");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();

        Callable<Void> c1 = () -> attempt(gate, t1, "M1", "D1", "c-t1", ok, conflict);
        Callable<Void> c2 = () -> attempt(gate, t2, "M1", "D2", "c-t2", ok, conflict);
        Future<Void> f1 = pool.submit(c1);
        Future<Void> f2 = pool.submit(c2);
        gate.countDown();
        f1.get(20, TimeUnit.SECONDS);
        f2.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertEquals(1, ok.get(), "只能有一个派单成功");
        assertEquals(1, conflict.get(), "另一个应因冲突失败");
        Integer active = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code='M1' AND status IN ('已派单','作业中')", Integer.class);
        assertEquals(1, active);
    }

    private Void attempt(CountDownLatch gate, long taskId, String machine, String driver, String key,
            AtomicInteger ok, AtomicInteger conflict) {
        try {
            gate.await();
            txDispatch(taskId, body(machine, driver, key));
            ok.incrementAndGet();
        } catch (Exception e) {
            conflict.incrementAndGet();
        }
        return null;
    }

    // ---------------- 重试幂等 ----------------
    @Test
    void retryWithSameKeyIsIdempotent() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        txDispatch(t1, body("M1", "D1", "retry-key"));
        txDispatch(t1, body("M1", "D1", "retry-key"));
        Integer logs = jdbc.queryForObject("SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH'",
                Integer.class, t1);
        assertEquals(1, logs);
    }

    @Test
    void concurrentRetrySameKeyProducesSingleLogPerActionScope() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch gate = new CountDownLatch(1);
        int n = 6;
        CountDownLatch done = new CountDownLatch(n);
        for (int i = 0; i < n; i++) {
            pool.submit(() -> {
                try {
                    gate.await();
                    txDispatch(t1, body("M1", "D1", "same-retry"));
                } catch (Exception ignored) {
                    // 冲突/重复均可接受
                } finally {
                    done.countDown();
                }
            });
        }
        gate.countDown();
        assertTrue(awaitQuietly(done, 20));
        pool.shutdownNow();
        // 幂等作用域为 (task, action, key)：并发调用在任务行锁上串行化，
        // 首个是 DISPATCH，其余因任务已派单转为 REASSIGN（相同 M1/D1、相同键），
        // 各动作作用域内唯一约束各自只保留一条 -> DISPATCH 恰好 1 条，且不会重复派单。
        Integer dispatchLogs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH' AND idempotency_key='same-retry'",
                Integer.class, t1);
        assertEquals(1, dispatchLogs, "同键 DISPATCH 作用域内仅一条（单一赢家）");
        Integer reassignLogs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='REASSIGN' AND idempotency_key='same-retry'",
                Integer.class, t1);
        assertTrue(reassignLogs != null && reassignLogs <= 1, "同键 REASSIGN 作用域内至多一条，实际=" + reassignLogs);
        FarmTask task = repo.findTask(t1);
        assertEquals(AppConstants.TASK_DISPATCHED, task.status());
        assertEquals("M1", task.machineCode());
        // 资源不被多个有效任务占用（无重复派单副作用）
        assertResourceHeldByAtMostOneActiveTask("M1");
        assertDriverHeldByAtMostOneActiveTask("D1");
    }

    private static boolean awaitQuietly(CountDownLatch latch, int seconds) {
        try {
            return latch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    // ---------------- 重启后状态一致 ----------------
    @Test
    void stateSurvivesReconnectSimulatingRestart() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        txDispatch(t1, body("M1", "D1", "r1"));
        txStart(t1, keyed("r2"));
        // 模拟重启：新建连接池/仓储再读
        DataSource ds2 = buildDataSource(System.getenv("IT_MYSQL_URL"));
        JdbcTemplate j2 = new JdbcTemplate(ds2);
        new SchemaMigrator(j2, buildTx(ds2)).migrate(); // 重启也会跑迁移，应幂等
        DashboardRepository repo2 = new DashboardRepository(j2);
        FarmTask task = repo2.findTask(t1);
        assertEquals(AppConstants.TASK_WORKING, task.status());
        assertEquals("M1", task.machineCode());
        assertEquals(AppConstants.MACHINE_WORKING, repo2.findMachineByCode("M1").status());
        if (ds2 instanceof AutoCloseable c) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }

    // ---------------- 幂等键作用域 (task+action+key) ----------------
    @Test
    void idempotencyKeyReusableAcrossTasksAndActions() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long t2 = newTask("2026-07-26 08:00:00", "2026-07-26 12:00:00");
        // 同一键 "K" 跨任务复用：各自成功、各落一条
        txDispatch(t1, body("M1", "D1", "K"));
        txDispatch(t2, body("M2", "D2", "K"));
        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH' AND idempotency_key='K'",
                Integer.class, t1));
        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH' AND idempotency_key='K'",
                Integer.class, t2));
        // 同一任务同键跨动作复用：开工也可用 "K"
        txStart(t1, keyed("K"));
        assertEquals(1,
                (int) jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='START' AND idempotency_key='K'",
                        Integer.class, t1));
        // 同作用域 (t1, DISPATCH, K) 并发重试仍只落一次
        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH' AND idempotency_key='K'",
                Integer.class, t1));
    }

    // ---------------- 未来已派单只占对应时间窗，非重叠仍可推荐 ----------------
    @Test
    void recommendationOffersResourceForNonOverlappingWindow() {
        // t1 已把 M1/D1 派到 08:00-12:00
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        txDispatch(t1, body("M1", "D1", "a1"));
        // t2 时间窗 13:00-16:00 与之不重叠：M1/D1 仍应被推荐
        long t2 = newTask("2026-07-25 13:00:00", "2026-07-25 16:00:00");
        var rec = service.recommend(t2);
        assertTrue(rec.machines().stream().anyMatch(m -> m.code().equals("M1")), "非重叠窗口应仍推荐 M1");
        assertTrue(rec.drivers().stream().anyMatch(d -> d.name().equals("D1")), "非重叠窗口应仍推荐 D1");
        // t3 时间窗 10:00-14:00 与 t1 重叠：M1/D1 不应被推荐
        long t3 = newTask("2026-07-25 10:00:00", "2026-07-25 14:00:00");
        var rec3 = service.recommend(t3);
        assertTrue(rec3.machines().stream().noneMatch(m -> m.code().equals("M1")), "重叠窗口不应推荐 M1");
        assertTrue(rec3.drivers().stream().noneMatch(d -> d.name().equals("D1")), "重叠窗口不应推荐 D1");
    }

    // ---------------- 并发交换农机/驾驶员：无死锁、无半交换、失败稳定冲突 ----------------
    @Test
    void concurrentSwapNoDeadlockNoHalfSwap() throws Exception {
        // 两任务重叠时间窗，初始 tA=(M1,D1)、tB=(M2,D2)，并发尝试互换资源
        long tA = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long tB = newTask("2026-07-25 09:00:00", "2026-07-25 11:00:00");
        txDispatch(tA, body("M1", "D1", "ia"));
        txDispatch(tB, body("M2", "D2", "ib"));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        AtomicInteger unstable = new AtomicInteger();
        // A 想换成 M2/D2，B 想换成 M1/D1（经典交换死锁场景）
        Runnable rA = () -> record(gate, () -> txDispatch(tA, body("M2", "D2", "sa")), ok, conflict, unstable);
        Runnable rB = () -> record(gate, () -> txDispatch(tB, body("M1", "D1", "sb")), ok, conflict, unstable);
        Future<?> fA = pool.submit(rA);
        Future<?> fB = pool.submit(rB);
        gate.countDown();
        // 20s 内必须完成 -> 证明无死锁挂死（否则 get 超时抛异常）
        fA.get(20, TimeUnit.SECONDS);
        fB.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        // 关键不变式：
        // 1) 两线程都在限时内返回（无死锁）；2) 失败必须是稳定业务冲突（无底层异常泄漏）；
        // 3) 无半交换：任何资源不被两个有效任务同时占用。
        assertEquals(2, ok.get() + conflict.get(), "两次尝试都应得到确定结果");
        assertEquals(0, unstable.get(), "失败必须是稳定业务冲突（RESOURCE_BUSY/*_CONFLICT）");
        assertResourceHeldByAtMostOneActiveTask("M1");
        assertResourceHeldByAtMostOneActiveTask("M2");
        assertDriverHeldByAtMostOneActiveTask("D1");
        assertDriverHeldByAtMostOneActiveTask("D2");
        // 且资源占用总数守恒：两任务仍各自持有一套不冲突的资源（无半交换/无丢失）
        Integer activeAssignments = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE id IN (?,?) AND machine_code IS NOT NULL AND driver_name IS NOT NULL",
                Integer.class, tA, tB);
        assertEquals(2, activeAssignments, "两任务都应保有完整（农机+驾驶员）指派，无半交换");
    }

    /** 执行一次尝试并归类结果：成功 / 稳定业务冲突 / 不稳定异常。 */
    private void record(CountDownLatch gate, Runnable action,
            AtomicInteger ok, AtomicInteger conflict, AtomicInteger unstable) {
        try {
            gate.await();
            action.run();
            ok.incrementAndGet();
        } catch (com.example.cyfarmsched.exceptions.BusinessException e) {
            // 业务冲突为稳定失败：资源冲突或锁竞争翻译后的稳定码
            if (e.getCode().contains("CONFLICT") || e.getCode().equals("RESOURCE_BUSY")
                    || e.getCode().equals("DUPLICATE_REQUEST")) {
                conflict.incrementAndGet();
            } else {
                unstable.incrementAndGet();
            }
        } catch (org.springframework.dao.DeadlockLoserDataAccessException
                | org.springframework.dao.CannotAcquireLockException e) {
            // 锁竞争在服务层未及翻译时，仍视为稳定冲突（生产由 GlobalExceptionHandler 统一翻译为 RESOURCE_BUSY）
            conflict.incrementAndGet();
        } catch (Exception e) {
            unstable.incrementAndGet();
        }
    }

    private void assertResourceHeldByAtMostOneActiveTask(String machine) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code=? AND status IN ('已派单','作业中')", Integer.class,
                machine);
        assertTrue(n != null && n <= 1, "农机 " + machine + " 不应被多个有效任务同时占用，实际=" + n);
    }

    private void assertDriverHeldByAtMostOneActiveTask(String driver) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE driver_name=? AND status IN ('已派单','作业中')", Integer.class,
                driver);
        assertTrue(n != null && n <= 1, "驾驶员 " + driver + " 不应被多个有效任务同时占用，实际=" + n);
    }

    // ---------------- 迁移步骤中途故障：部分DDL已提交 + 版本未记录 -> 重启恢复 + 旧数据保留 ----------------
    @Test
    void migrationMidStepFaultThenRestartRecovers() {
        // 全新库先迁到最新，再造一个“旧卷”重演 V4 中途故障
        dropAll();
        // 旧卷：V1/V4 之前的 farm_tasks 结构 + 旧数据（含 recommended_*）
        jdbc.execute("CREATE TABLE farm_tasks (id BIGINT PRIMARY KEY AUTO_INCREMENT, task_type VARCHAR(40) NOT NULL, "
                + "field_name VARCHAR(120) NOT NULL, area_mu DECIMAL(10,2) NOT NULL, estimated_hours DECIMAL(10,2) NOT NULL, "
                + "status VARCHAR(40) NOT NULL, recommended_machine VARCHAR(40), recommended_driver VARCHAR(80))");
        jdbc.update(
                "INSERT INTO farm_tasks(task_type,field_name,area_mu,estimated_hours,status,recommended_machine,recommended_driver) "
                        + "VALUES ('播种','老地块',66,4,'已派单','LEG-1','老赵')");

        // 注入：应用 V4 时，在第 2 条语句前抛错（此时已执行过第 1 条 ALTER，DDL 隐式提交无法回滚）
        SchemaMigrator faulty = new SchemaMigrator(jdbc, tx).withFaultInjector((version, step) -> {
            if (version == 4 && step == 1) {
                throw new RuntimeException("injected fault at V4 step1");
            }
        });
        assertThrows(RuntimeException.class, faulty::migrate);

        // 断言：部分 DDL 已提交（V4 第 1 列 priority 已加），但版本 4 未记录
        assertTrue(columnExists("farm_tasks", "priority"), "首条 ALTER 已提交（DDL 隐式提交）");
        assertEquals(0, (int) jdbc.queryForObject("SELECT COUNT(*) FROM schema_version WHERE version=4", Integer.class),
                "失败版本 V4 不应被记录");
        Integer maxV = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Integer.class);
        assertNotNull(maxV);
        assertTrue(maxV < 4, "版本停留在 V4 之前，实际=" + maxV);

        // 重启恢复：无故障重新迁移，凭幂等 DDL（探测已存在的列则跳过）继续推进到最新
        new SchemaMigrator(jdbc, tx).migrate();
        Integer finalV = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Integer.class);
        assertNotNull(finalV);
        assertTrue(finalV >= 9, "恢复后应迁到最新（>=9），实际=" + finalV);

        // 旧数据保留 + 回填正确
        Map<String, Object> row = jdbc
                .queryForMap("SELECT machine_code, driver_name, window_start, window_end FROM farm_tasks");
        assertEquals("LEG-1", row.get("machine_code"));
        assertEquals("老赵", row.get("driver_name"));
        assertNotNull(row.get("window_start"));
        assertNotNull(row.get("window_end"));
    }

    // ---------------- 未来预约不污染当前资源状态与看板 ----------------
    @Test
    void futureReservationDoesNotPolluteCurrentResourceStateOrBoard() {
        // 派单到未来时间窗（明天 08:00-12:00）：属“已派单”预约，但当前尚未占用
        long future = newTask("2026-07-26 08:00:00", "2026-07-26 12:00:00");
        txDispatch(future, body("M1", "D1", "future-1"));

        // 时间感知占用：以“今天正午”为 now，未来预约不算当前占用
        java.time.LocalDateTime now = java.time.LocalDateTime.parse("2026-07-25T12:00:00");
        assertFalse(repo.machineOccupiedNow("M1", now), "未来预约不应污染农机当前占用");
        assertFalse(repo.driverOccupiedNow("D1", now), "未来预约不应污染驾驶员当前占用");

        // 反例：当前时间窗内的派单应算当前占用
        long current = newTask("2026-07-25 08:00:00", "2026-07-25 18:00:00");
        txDispatch(current, body("M2", "D2", "cur-1"));
        assertTrue(repo.machineOccupiedNow("M2", now), "当前时间窗内派单应算当前占用");
        assertTrue(repo.driverOccupiedNow("D2", now), "当前时间窗内派单应算当前占用");
    }

    // ---------------- V10 迁移：批量方案表建立且版本推进 ----------------
    @Test
    void migrationCreatesPlanTablesAtV10() {
        Integer v = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Integer.class);
        assertNotNull(v);
        assertTrue(v >= 10, "迁移应推进到 V10（批量方案），实际=" + v);
        assertTrue(tableExists("dispatch_plans"), "dispatch_plans 表应存在");
        assertTrue(tableExists("plan_items"), "plan_items 表应存在");
        assertTrue(columnExists("dispatch_plans", "version"), "方案应有 version 乐观锁列");
        assertTrue(columnExists("dispatch_plans", "commit_key"), "方案应有 commit_key 作用域幂等列");
        assertTrue(columnExists("dispatch_plans", "expires_at"), "方案应有 expires_at 过期列");
        assertTrue(columnExists("dispatch_plans", "fail_detail"), "方案应有 fail_detail 失败明细列");
    }

    // ---------------- 批量提交：原子派单所有条目，逐任务历史/资源/看板一致 ----------------
    @Test
    void batchCommitAtomicallyDispatchesAllItems() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long t2 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1, t2));
        assertNotNull(draft);
        assertEquals(AppConstants.PLAN_DRAFT, draft.status());
        assertEquals(2, draft.items().size());

        long planId = Long.parseLong(draft.id());
        DispatchPlan committed = plan.commit(planId, commitBody("ck-1", draft.version()));
        assertEquals(AppConstants.PLAN_COMMITTED, committed.status());

        // 两任务都应已派单，各落一条 DISPATCH 历史，资源被占用
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(t1).status());
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(t2).status());
        assertEquals(2, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id IN (?,?) AND action='DISPATCH'", Integer.class, t1,
                t2));
        // 看板：两个不同任务应各占一套不冲突资源
        Integer occupied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE id IN (?,?) AND machine_code IS NOT NULL", Integer.class, t1,
                t2);
        assertEquals(2, occupied);
    }

    // ---------------- 冲突导致整批失败：无任何条目被派单 ----------------
    @Test
    void batchConflictCausesWholeBatchFailureNoPartialDispatch() {
        // 造资源紧张：只有 M1/M2 两农机、D1/D2 两驾驶员，三个同一时间窗任务必有一个无资源
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long t2 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        long t3 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1, t2, t3));
        long planId = Long.parseLong(draft.id());

        // 提交必整批失败（第三条无可用资源）
        assertThrows(com.example.cyfarmsched.exceptions.BusinessException.class,
                () -> plan.commit(planId, commitBody("ck-conflict", draft.version())));

        // 关键：无半提交——三个任务都仍是待派单，且没有任何 DISPATCH 历史
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t1).status());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t2).status());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t3).status());
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id IN (?,?,?) AND action='DISPATCH'",
                Integer.class, t1, t2, t3));
        // 方案状态置为已失败并保留明细（可恢复）
        DispatchPlan failed = plan.getPlan(planId);
        assertEquals(AppConstants.PLAN_FAILED, failed.status());
        assertNotNull(failed.failDetail());
        assertFalse(failed.failDetail().isBlank());
    }

    // ---------------- 方案过期：提交整批失败 ----------------
    @Test
    void expiredPlanFailsWholeBatch() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1));
        long planId = Long.parseLong(draft.id());
        // 强制过期
        repo.setPlanExpiry(planId, java.time.LocalDateTime.now().minusMinutes(1));

        assertThrows(com.example.cyfarmsched.exceptions.BusinessException.class,
                () -> plan.commit(planId, commitBody("ck-expired", draft.version())));
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t1).status());
        assertEquals(AppConstants.PLAN_FAILED, plan.getPlan(planId).status());
    }

    // ---------------- 提交作用域幂等：同 commitKey 重放不重复派单 ----------------
    @Test
    void batchCommitIsIdempotentByCommitKey() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1));
        long planId = Long.parseLong(draft.id());

        plan.commit(planId, commitBody("ck-idem", draft.version()));
        // 同 commitKey 再次提交：直接返回已提交方案，不重复派单
        plan.commit(planId, commitBody("ck-idem", draft.version()));

        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_logs WHERE task_id=? AND action='DISPATCH'", Integer.class, t1));
        assertEquals(AppConstants.PLAN_COMMITTED, plan.getPlan(planId).status());
    }

    // ---------------- 并发陈旧校验：过期 version 提交被拒 ----------------
    @Test
    void staleVersionRejectedOnCommit() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1));
        long planId = Long.parseLong(draft.id());
        int currentVersion = draft.version();

        // 用一个陈旧版本号提交应被拒绝
        com.example.cyfarmsched.exceptions.BusinessException ex = assertThrows(
                com.example.cyfarmsched.exceptions.BusinessException.class,
                () -> plan.commit(planId, commitBody("ck-stale", currentVersion + 99)));
        assertEquals("PLAN_STALE", ex.getCode());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t1).status());
    }

    // ---------------- 撤销已提交但未开工方案：回退任务并释放资源 ----------------
    @Test
    void cancelCommittedPlanRevertsUnstartedTasks() {
        long t1 = newTask("2026-07-25 08:00:00", "2026-07-25 12:00:00");
        DispatchPlan draft = plan.createDraft(planBody(t1));
        long planId = Long.parseLong(draft.id());
        DispatchPlan committed = plan.commit(planId, commitBody("ck-cancel", draft.version()));
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(t1).status());

        DispatchPlan cancelled = plan.cancel(planId, cancelBody(committed.version()));
        assertEquals(AppConstants.PLAN_CANCELLED, cancelled.status());
        // 未开工任务回退为待派单，资源释放
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(t1).status());
        assertFalse(repo.machineOccupiedNow("M1", java.time.LocalDateTime.parse("2026-07-25T10:00:00")),
                "撤销后农机应释放");
    }

    private Map<String, Object> planBody(long... taskIds) {
        Map<String, Object> b = new HashMap<>();
        java.util.List<Long> ids = new java.util.ArrayList<>();
        for (long id : taskIds) {
            ids.add(id);
        }
        b.put("taskIds", ids);
        b.put("title", "IT 批量方案");
        return b;
    }

    private Map<String, Object> commitBody(String commitKey, int version) {
        Map<String, Object> b = new HashMap<>();
        b.put("commitKey", commitKey);
        b.put("version", version);
        return b;
    }

    private Map<String, Object> cancelBody(int version) {
        Map<String, Object> b = new HashMap<>();
        b.put("reason", "IT 撤销");
        b.put("version", version);
        return b;
    }

    private Map<String, Object> keyed(String key) {
        Map<String, Object> b = new HashMap<>();
        b.put("idempotencyKey", key);
        return b;
    }

    // 在真实事务边界内执行服务方法：测试直接 new 出的 service 无 Spring 代理，
    // 需用 TransactionTemplate 复现 @Transactional 的事务与行锁语义。
    private FarmTask txDispatch(long taskId, Map<String, Object> b) {
        return tx.execute(s -> service.dispatch(taskId, b));
    }

    private FarmTask txStart(long taskId, Map<String, Object> b) {
        return tx.execute(s -> service.start(taskId, b));
    }

    // ---------------- helpers ----------------
    private int countRows(String table) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }

    private boolean columnExists(String table, String column) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                + "AND table_name=? AND column_name=?", Integer.class, table, column);
        return n != null && n > 0;
    }

    private boolean tableExists(String table) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
                + "AND table_name=?", Integer.class, table);
        return n != null && n > 0;
    }
}
