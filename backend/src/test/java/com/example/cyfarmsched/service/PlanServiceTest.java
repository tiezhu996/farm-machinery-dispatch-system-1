package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.*;
import com.example.cyfarmsched.repository.DashboardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 批量调度方案服务的单元测试（内存 Fake 仓储）：
 * 预演推荐/冲突/工时、原子提交、任一冲突整批失败、撤销、陈旧校验、作用域幂等。
 */
class PlanServiceTest {

    private PlanFakeRepo repo;
    private DispatchService dispatch;
    private PlanService plan;

    @BeforeEach
    void setUp() {
        repo = new PlanFakeRepo();
        dispatch = new DispatchService(repo);
        plan = new PlanService(repo, dispatch);
        repo.seedMachine("M1", AppConstants.MACHINE_IDLE);
        repo.seedMachine("M2", AppConstants.MACHINE_IDLE);
        repo.seedDriver("D1", AppConstants.DRIVER_AVAILABLE);
        repo.seedDriver("D2", AppConstants.DRIVER_AVAILABLE);
    }

    private Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i].toString(), kv[i + 1]);
        }
        return m;
    }

    @Test
    void createDraftPreviewsRecommendationsAndHours() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        repo.seedTask(2L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1", "2")));
        assertEquals(AppConstants.PLAN_DRAFT, p.status());
        assertEquals(2, p.items().size());
        // 两条重叠任务应被推荐到不同资源且均可行
        assertTrue(p.items().stream().allMatch(it -> "ok".equals(it.previewStatus())));
        assertTrue(p.items().stream().allMatch(it -> it.machineCode() != null && it.driverName() != null));
        assertTrue(p.items().stream().allMatch(it -> it.estimatedHours() > 0));
    }

    @Test
    void commitAtomicallyDispatchesAllItems() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        repo.seedTask(2L, AppConstants.TASK_PENDING, null, null, "2026-07-25 11:00:00", "2026-07-25 13:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1", "2")));
        DispatchPlan committed = plan.commit(Long.parseLong(p.id()), map("commitKey", "ck1"));
        assertEquals(AppConstants.PLAN_COMMITTED, committed.status());
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(1L).status());
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(2L).status());
    }

    @Test
    void conflictCausesWholeBatchFailureNoPartialDispatch() {
        // 两条重叠任务但只有一个可用资源 -> 至少一条冲突 -> 整批失败，且无任务被派单
        repo = new PlanFakeRepo();
        dispatch = new DispatchService(repo);
        plan = new PlanService(repo, dispatch);
        repo.seedMachine("M1", AppConstants.MACHINE_IDLE);
        repo.seedDriver("D1", AppConstants.DRIVER_AVAILABLE);
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 12:00:00");
        repo.seedTask(2L, AppConstants.TASK_PENDING, null, null, "2026-07-25 09:00:00", "2026-07-25 11:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1", "2")));
        long pid = Long.parseLong(p.id());
        BusinessException ex = assertThrows(BusinessException.class, () -> plan.commit(pid, map("commitKey", "ck2")));
        assertEquals("PLAN_CONFLICT", ex.getCode());
        // 整批失败：无任务被派单
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(1L).status());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(2L).status());
        assertEquals(AppConstants.PLAN_FAILED, repo.findPlan(pid).status());
        assertFalse(repo.findPlan(pid).failDetail().isBlank()); // 失败明细可恢复
    }

    @Test
    void expiredPlanFailsWholeBatch() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1")));
        long pid = Long.parseLong(p.id());
        repo.forceExpire(pid); // 人为过期
        BusinessException ex = assertThrows(BusinessException.class, () -> plan.commit(pid, map("commitKey", "ck3")));
        assertEquals("PLAN_EXPIRED", ex.getCode());
        assertEquals(AppConstants.PLAN_FAILED, repo.findPlan(pid).status());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(1L).status());
    }

    @Test
    void staleVersionRejectedOnCommit() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1")));
        long pid = Long.parseLong(p.id());
        // 传入错误的旧版本号 -> 陈旧校验失败
        BusinessException ex = assertThrows(BusinessException.class,
                () -> plan.commit(pid, map("commitKey", "ck4", "version", p.version() + 5)));
        assertEquals("PLAN_STALE", ex.getCode());
    }

    @Test
    void commitIsIdempotentByCommitKey() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1")));
        long pid = Long.parseLong(p.id());
        plan.commit(pid, map("commitKey", "same-commit"));
        // 同 commitKey 再次提交 -> 返回同一方案，不重复派单
        DispatchPlan again = plan.commit(pid, map("commitKey", "same-commit"));
        assertEquals(AppConstants.PLAN_COMMITTED, again.status());
        long dispatchLogs = repo.logsByTask(1L).stream().filter(l -> "DISPATCH".equals(l.action())).count();
        assertEquals(1, dispatchLogs);
    }

    @Test
    void cancelCommittedPlanRevertsUnstartedTasks() {
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null, "2026-07-25 08:00:00", "2026-07-25 10:00:00");
        DispatchPlan p = plan.createDraft(map("taskIds", List.of("1")));
        long pid = Long.parseLong(p.id());
        plan.commit(pid, map("commitKey", "ck5"));
        assertEquals(AppConstants.TASK_DISPATCHED, repo.findTask(1L).status());
        // 撤销未开工方案 -> 任务回退待派单、资源释放
        DispatchPlan cancelled = plan.cancel(pid, map("reason", "计划调整"));
        assertEquals(AppConstants.PLAN_CANCELLED, cancelled.status());
        assertEquals(AppConstants.TASK_PENDING, repo.findTask(1L).status());
    }

    // ==================== 内存 Fake 仓储（含方案支持） ====================
    static class PlanFakeRepo extends DashboardRepository {
        private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        final Map<Long, FarmTask> tasks = new HashMap<>();
        final Map<String, String> machineStatus = new LinkedHashMap<>();
        final Map<String, String> driverStatus = new LinkedHashMap<>();
        final List<DispatchLog> logs = new ArrayList<>();
        final Map<String, DispatchLog> keyIndex = new HashMap<>();
        // plans
        final Map<Long, Object[]> plans = new HashMap<>(); // id -> {title,date,field,status,version,expiresAt,failDetail,commitKey,createdAt}
        final Map<Long, List<Object[]>> items = new HashMap<>(); // planId -> [{itemId,taskId,machine,driver,hours,preview,reason}]
        long logSeq = 0;
        long planSeq = 0;
        long itemSeq = 0;

        PlanFakeRepo() {
            super(null);
        }

        void seedTask(long id, String status, String machine, String driver, String start, String end) {
            tasks.put(id, new FarmTask(String.valueOf(id), "耕地", "田", 100, 5,
                    status, "中", machine, driver, start, end, start + " ~ " + end));
        }

        void seedMachine(String code, String status) {
            machineStatus.put(code, status);
        }

        void seedDriver(String name, String status) {
            driverStatus.put(name, status);
        }

        void forceExpire(long planId) {
            plans.get(planId)[5] = LocalDateTime.now().minusMinutes(1).format(F);
        }

        // ---- tasks / resources ----
        @Override public FarmTask findTask(long id) { return tasks.get(id); }
        @Override public FarmTask lockTask(long id) { return tasks.get(id); }
        @Override public void lockResources(String m, String d) { }
        @Override public void lockResourcesOrdered(Collection<String> m, Collection<String> d) { }

        @Override
        public Machine findMachineByCode(String code) {
            return machineStatus.containsKey(code)
                    ? new Machine("0", code, code, "M", "", 100, "", machineStatus.get(code), "", "", 0, "") : null;
        }

        @Override
        public Driver findDriverByName(String name) {
            return driverStatus.containsKey(name)
                    ? new Driver("0", name, "", "", "", "", 0, 5, driverStatus.get(name)) : null;
        }

        @Override
        public List<Machine> machines() {
            List<Machine> l = new ArrayList<>();
            machineStatus.forEach((c, s) -> l.add(new Machine("0", c, c, "M", "", 100, "", s, "", "", 0, "")));
            return l;
        }

        @Override
        public List<Driver> drivers() {
            List<Driver> l = new ArrayList<>();
            driverStatus.forEach((n, s) -> l.add(new Driver("0", n, "", "", "", "", 0, 5, s)));
            return l;
        }

        @Override
        public List<FarmTask> pendingTasksByFilter(String date, String field) {
            return tasks.values().stream()
                    .filter(t -> AppConstants.TASK_PENDING.equals(t.status()))
                    .filter(t -> date == null || t.windowStart().startsWith(date))
                    .filter(t -> field == null || field.equals(t.field()))
                    .toList();
        }

        @Override
        public void updateTaskAssignment(long id, String status, String machineCode, String driverName) {
            FarmTask t = tasks.get(id);
            tasks.put(id, new FarmTask(t.id(), t.type(), t.field(), t.areaMu(), t.estimatedHours(),
                    status, t.priority(), machineCode, driverName, t.windowStart(), t.windowEnd(), t.plannedWindow()));
        }

        @Override
        public void updateTaskStatus(long id, String status) {
            FarmTask t = tasks.get(id);
            tasks.put(id, new FarmTask(t.id(), t.type(), t.field(), t.areaMu(), t.estimatedHours(),
                    status, t.priority(), t.machineCode(), t.driverName(), t.windowStart(), t.windowEnd(), t.plannedWindow()));
        }

        @Override
        public int countMachineConflicts(String machineCode, LocalDateTime start, LocalDateTime end, long excludeId) {
            return (int) tasks.values().stream()
                    .filter(t -> !t.id().equals(String.valueOf(excludeId)))
                    .filter(t -> machineCode.equals(t.machineCode()))
                    .filter(t -> DispatchRules.isActive(t.status()))
                    .filter(t -> DispatchRules.overlaps(LocalDateTime.parse(t.windowStart(), F),
                            LocalDateTime.parse(t.windowEnd(), F), start, end))
                    .count();
        }

        @Override
        public int countDriverConflicts(String driverName, LocalDateTime start, LocalDateTime end, long excludeId) {
            return (int) tasks.values().stream()
                    .filter(t -> !t.id().equals(String.valueOf(excludeId)))
                    .filter(t -> driverName.equals(t.driverName()))
                    .filter(t -> DispatchRules.isActive(t.status()))
                    .filter(t -> DispatchRules.overlaps(LocalDateTime.parse(t.windowStart(), F),
                            LocalDateTime.parse(t.windowEnd(), F), start, end))
                    .count();
        }

        @Override public boolean machineOccupiedNow(String m, LocalDateTime now) {
            return tasks.values().stream().filter(t -> m.equals(t.machineCode())).anyMatch(t -> DispatchRules.isActive(t.status()));
        }
        @Override public boolean driverOccupiedNow(String d, LocalDateTime now) {
            return tasks.values().stream().filter(t -> d.equals(t.driverName())).anyMatch(t -> DispatchRules.isActive(t.status()));
        }
        @Override public void setMachineStatus(String m, String s, String c) { if (m != null) machineStatus.put(m, s); }
        @Override public void setDriverStatus(String d, String s) { if (d != null) driverStatus.put(d, s); }

        @Override
        public DispatchLog findLogByScope(long taskId, String action, String key) {
            return key == null ? null : keyIndex.get(taskId + "|" + action + "|" + key);
        }

        @Override
        public void insertLog(long taskId, String action, String from, String to, String machine, String driver,
                              LocalDateTime s, LocalDateTime e, String key, String detail) {
            if (key != null && keyIndex.containsKey(taskId + "|" + action + "|" + key)) {
                throw new org.springframework.dao.DuplicateKeyException("dup");
            }
            DispatchLog log = new DispatchLog(String.valueOf(++logSeq), String.valueOf(taskId), action, from, to,
                    machine, driver, s == null ? null : s.format(F), e == null ? null : e.format(F),
                    detail, LocalDateTime.now().format(F));
            logs.add(log);
            if (key != null) keyIndex.put(taskId + "|" + action + "|" + key, log);
        }

        @Override
        public List<DispatchLog> logsByTask(long taskId) {
            return logs.stream().filter(l -> l.taskId().equals(String.valueOf(taskId))).toList();
        }

        // ---- plans ----
        @Override
        public long insertPlan(String title, String date, String field, LocalDateTime expiresAt) {
            long id = ++planSeq;
            plans.put(id, new Object[]{title, date, field, AppConstants.PLAN_DRAFT, 0,
                    expiresAt == null ? null : expiresAt.format(F), "", null, LocalDateTime.now().format(F)});
            items.put(id, new ArrayList<>());
            return id;
        }

        private DispatchPlan toPlan(long id) {
            Object[] p = plans.get(id);
            if (p == null) return null;
            return new DispatchPlan(String.valueOf(id), (String) p[0], (String) p[1], (String) p[2],
                    (String) p[3], (Integer) p[4], (String) p[5], (String) p[6], (String) p[8], (String) p[8], List.of());
        }

        @Override public DispatchPlan findPlan(long id) { return toPlan(id); }
        @Override public DispatchPlan lockPlan(long id) { return toPlan(id); }

        @Override
        public List<DispatchPlan> allPlans() {
            List<DispatchPlan> l = new ArrayList<>();
            plans.keySet().forEach(id -> l.add(toPlan(id)));
            return l;
        }

        @Override
        public List<PlanItem> planItems(long planId) {
            List<PlanItem> l = new ArrayList<>();
            for (Object[] it : items.getOrDefault(planId, List.of())) {
                long taskId = (Long) it[1];
                FarmTask t = tasks.get(taskId);
                l.add(new PlanItem(String.valueOf(it[0]), String.valueOf(planId), String.valueOf(taskId),
                        t == null ? "" : t.type(), t == null ? "" : t.field(),
                        (String) it[2], (String) it[3], (Double) it[4],
                        t == null ? null : t.windowStart(), t == null ? null : t.windowEnd(),
                        (String) it[5], (String) it[6]));
            }
            return l;
        }

        @Override
        public void insertPlanItem(long planId, long taskId, String machine, String driver, double hours) {
            items.get(planId).add(new Object[]{++itemSeq, taskId, machine, driver, hours, "pending", ""});
        }

        @Override
        public void updatePlanItemAssignment(long planId, long taskId, String machine, String driver) {
            for (Object[] it : items.get(planId)) {
                if ((Long) it[1] == taskId) { it[2] = machine; it[3] = driver; }
            }
        }

        @Override
        public void updatePlanItemPreview(long itemId, String previewStatus, String reason) {
            items.values().forEach(list -> list.forEach(it -> {
                if ((Long) it[0] == itemId) { it[5] = previewStatus; it[6] = reason; }
            }));
        }

        @Override
        public int updatePlanStatusWithVersion(long id, String newStatus, int expectedVersion, String failDetail, String commitKey) {
            Object[] p = plans.get(id);
            if (p == null || (Integer) p[4] != expectedVersion) {
                return 0;
            }
            p[3] = newStatus;
            p[4] = (Integer) p[4] + 1;
            p[6] = failDetail == null ? "" : failDetail;
            p[7] = commitKey;
            return 1;
        }

        @Override
        public void setPlanExpiry(long id, LocalDateTime expiresAt) {
            plans.get(id)[5] = expiresAt == null ? null : expiresAt.format(F);
        }

        @Override
        public DispatchPlan findPlanByCommitKey(String commitKey) {
            if (commitKey == null) return null;
            for (Long id : plans.keySet()) {
                if (commitKey.equals(plans.get(id)[7])) return toPlan(id);
            }
            return null;
        }
    }
}
