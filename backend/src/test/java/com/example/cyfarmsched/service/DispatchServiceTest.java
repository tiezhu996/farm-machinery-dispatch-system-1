package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.DispatchLog;
import com.example.cyfarmsched.model.Driver;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import com.example.cyfarmsched.repository.DashboardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用内存 Fake 仓储验证调度闭环语义（不依赖数据库或新增依赖）：
 * 派单/改派/开工/完工/取消、时间窗冲突、幂等键绑定、无效资源、
 * 粘性状态（维修中/休息）与按有效占用重算资源状态。
 */
class DispatchServiceTest {

    private FakeRepo repo;
    private DispatchService service;

    @BeforeEach
    void setUp() {
        repo = new FakeRepo();
        service = new DispatchService(repo);
        repo.seedTask(1L, AppConstants.TASK_PENDING, null, null,
                "2026-07-25 08:00:00", "2026-07-25 12:00:00");
        repo.seedMachine("NJ-2026-002", AppConstants.MACHINE_IDLE);
        repo.seedMachine("NJ-2026-004", AppConstants.MACHINE_IDLE);
        repo.seedMachine("NJ-2026-003", AppConstants.MACHINE_REPAIR); // 维修中
        repo.seedDriver("何燕", AppConstants.DRIVER_AVAILABLE);
        repo.seedDriver("赵丹", AppConstants.DRIVER_AVAILABLE);
        repo.seedDriver("刘强", AppConstants.DRIVER_RESTING); // 休息
    }

    private Map<String, Object> dispatchBody(String machine, String driver, String key) {
        Map<String, Object> b = new HashMap<>();
        b.put("machineCode", machine);
        b.put("driverName", driver);
        if (key != null) {
            b.put("idempotencyKey", key);
        }
        return b;
    }

    private Map<String, Object> keyed(String key) {
        Map<String, Object> b = new HashMap<>();
        b.put("idempotencyKey", key);
        return b;
    }

    @Test
    void dispatchUpdatesTaskAndResources() {
        FarmTask task = service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        assertEquals(AppConstants.TASK_DISPATCHED, task.status());
        assertEquals("NJ-2026-002", task.machineCode());
        assertEquals(AppConstants.MACHINE_WORKING, repo.machineStatus.get("NJ-2026-002")); // 已占用
        assertEquals(AppConstants.DRIVER_ON_DUTY, repo.driverStatus.get("何燕"));
        assertEquals(1, repo.logsByTask(1L).size());
    }

    @Test
    void dispatchThenSameKeyIsNotSilentlyReplayedAsReassign() {
        // 首次派单（DISPATCH），随后同键再次调用：此时任务已派单 -> 视为 REASSIGN，
        // 不得被静默重放；应真正执行改派并新增一条 REASSIGN 历史。
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "same-key"));
        service.dispatch(1L, dispatchBody("NJ-2026-004", "赵丹", "same-key"));
        assertEquals(2, repo.logsByTask(1L).size());
        assertTrue(repo.logsByTask(1L).stream().anyMatch(l -> "DISPATCH".equals(l.action())));
        assertTrue(repo.logsByTask(1L).stream().anyMatch(l -> "REASSIGN".equals(l.action())));
    }

    @Test
    void sameActionSameKeyReplayIsIdempotent() {
        // 同一动作(START)同键重放：第二次直接返回当前状态，不新增历史。
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "d1"));
        service.start(1L, keyed("start-key"));
        service.start(1L, keyed("start-key"));
        long startLogs = repo.logsByTask(1L).stream().filter(l -> "START".equals(l.action())).count();
        assertEquals(1, startLogs); // 幂等：仅一条 START
    }

    @Test
    void idempotencyKeyReuseAcrossTasksAllowed() {
        repo.seedTask(2L, AppConstants.TASK_PENDING, null, null,
                "2026-07-25 14:00:00", "2026-07-25 18:00:00");
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "shared"));
        // 同一幂等键用于另一任务 -> 允许（作用域按任务隔离），各自落一条日志
        FarmTask t2 = service.dispatch(2L, dispatchBody("NJ-2026-004", "赵丹", "shared"));
        assertEquals(AppConstants.TASK_DISPATCHED, t2.status());
        assertEquals(1, repo.logsByTask(1L).size());
        assertEquals(1, repo.logsByTask(2L).size());
    }

    @Test
    void idempotencyKeyReuseAcrossActionsAllowed() {
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "kdup"));
        // 同一键用于不同动作（开工）-> 允许（作用域按动作隔离）
        FarmTask task = service.start(1L, keyed("kdup"));
        assertEquals(AppConstants.TASK_WORKING, task.status());
        assertTrue(repo.logsByTask(1L).stream().anyMatch(l -> "START".equals(l.action())));
    }

    @Test
    void conflictingWindowRejected() {
        repo.seedTask(2L, AppConstants.TASK_DISPATCHED, "NJ-2026-002", "何燕",
                "2026-07-25 10:00:00", "2026-07-25 14:00:00");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k2")));
        assertEquals("MACHINE_CONFLICT", ex.getCode());
    }

    @Test
    void repairMachineRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(1L, dispatchBody("NJ-2026-003", "何燕", "k3")));
        assertEquals("MACHINE_UNAVAILABLE", ex.getCode());
    }

    @Test
    void restingDriverRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(1L, dispatchBody("NJ-2026-002", "刘强", "k4")));
        assertEquals("DRIVER_UNAVAILABLE", ex.getCode());
    }

    @Test
    void unknownMachineRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(1L, dispatchBody("NJ-9999", "何燕", "k5")));
        assertEquals("MACHINE_NOT_FOUND", ex.getCode());
    }

    @Test
    void reassignReleasesOldResourceAndOccupiesNew() {
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        FarmTask task = service.dispatch(1L, dispatchBody("NJ-2026-004", "赵丹", "k2"));
        assertEquals("NJ-2026-004", task.machineCode());
        assertEquals(AppConstants.MACHINE_IDLE, repo.machineStatus.get("NJ-2026-002")); // 旧农机释放
        assertEquals(AppConstants.DRIVER_AVAILABLE, repo.driverStatus.get("何燕")); // 旧驾驶员释放
        assertEquals(AppConstants.MACHINE_WORKING, repo.machineStatus.get("NJ-2026-004")); // 新农机占用
        assertTrue(repo.logsByTask(1L).stream().anyMatch(l -> "REASSIGN".equals(l.action())));
    }

    @Test
    void reassignWhileWorkingKeepsWorkingStatus() {
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        service.start(1L, keyed("k2"));
        // 作业中改派：任务状态保持作业中，不抛非法流转
        FarmTask task = service.dispatch(1L, dispatchBody("NJ-2026-004", "赵丹", "k3"));
        assertEquals(AppConstants.TASK_WORKING, task.status());
        assertEquals("NJ-2026-004", task.machineCode());
        assertEquals(AppConstants.MACHINE_IDLE, repo.machineStatus.get("NJ-2026-002"));
    }

    @Test
    void fullLifecycleFlow() {
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        assertEquals(AppConstants.TASK_WORKING, service.start(1L, keyed("k2")).status());
        assertEquals(AppConstants.MACHINE_WORKING, repo.machineStatus.get("NJ-2026-002"));
        assertEquals(AppConstants.TASK_DONE, service.complete(1L, keyed("k3")).status());
        assertEquals(AppConstants.MACHINE_IDLE, repo.machineStatus.get("NJ-2026-002")); // 完工释放
        assertEquals(AppConstants.DRIVER_AVAILABLE, repo.driverStatus.get("何燕"));
    }

    @Test
    void cannotCompletePendingTask() {
        assertEquals("ILLEGAL_TRANSITION",
                assertThrows(BusinessException.class, () -> service.complete(1L, keyed("k9"))).getCode());
    }

    @Test
    void cancelReleasesResources() {
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        FarmTask task = service.cancel(1L, keyed("k2"));
        assertEquals(AppConstants.TASK_CANCELLED, task.status());
        assertEquals(AppConstants.DRIVER_AVAILABLE, repo.driverStatus.get("何燕"));
        assertEquals(AppConstants.MACHINE_IDLE, repo.machineStatus.get("NJ-2026-002"));
    }

    @Test
    void completeKeepsMachineBusyWhenOtherActiveTaskExists() {
        // 农机 002 同时承载两个不重叠时间窗的任务
        repo.seedTask(2L, AppConstants.TASK_PENDING, null, null,
                "2026-07-25 13:00:00", "2026-07-25 16:00:00");
        service.dispatch(1L, dispatchBody("NJ-2026-002", "何燕", "k1"));
        service.dispatch(2L, dispatchBody("NJ-2026-002", "赵丹", "k2"));
        service.start(1L, keyed("k3"));
        service.complete(1L, keyed("k4"));
        // 任务2 仍有效占用该农机 -> 农机不应被误置空闲
        assertEquals(AppConstants.MACHINE_WORKING, repo.machineStatus.get("NJ-2026-002"));
    }

    // ==================== 内存 Fake 仓储 ====================
    static class FakeRepo extends DashboardRepository {
        private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        final Map<Long, FarmTask> tasks = new HashMap<>();
        final Map<String, String> machineStatus = new LinkedHashMap<>();
        final Map<String, String> driverStatus = new LinkedHashMap<>();
        final List<DispatchLog> logs = new ArrayList<>();
        final Map<String, DispatchLog> keyIndex = new HashMap<>();
        long logSeq = 0;

        FakeRepo() {
            super(null);
        }

        void seedTask(long id, String status, String machine, String driver, String start, String end) {
            tasks.put(id, new FarmTask(String.valueOf(id), "耕地", "北岭", 100, 5,
                    status, "中", machine, driver, start, end, start + " ~ " + end));
        }

        void seedMachine(String code, String status) {
            machineStatus.put(code, status);
        }

        void seedDriver(String name, String status) {
            driverStatus.put(name, status);
        }

        @Override
        public FarmTask findTask(long id) {
            return tasks.get(id);
        }

        @Override
        public FarmTask lockTask(long id) {
            return tasks.get(id);
        }

        @Override
        public void lockResources(String machineCode, String driverName) {
            // 内存 Fake 无需真实行锁
        }

        @Override
        public void lockResourcesOrdered(java.util.Collection<String> machineCodes,
                                         java.util.Collection<String> driverNames) {
            // 内存 Fake 无需真实行锁
        }

        @Override
        public Machine findMachineByCode(String code) {
            if (!machineStatus.containsKey(code)) {
                return null;
            }
            return new Machine("0", code, code, "M", "", 100, "", machineStatus.get(code), "", "", 0, "");
        }

        @Override
        public Driver findDriverByName(String name) {
            if (!driverStatus.containsKey(name)) {
                return null;
            }
            return new Driver("0", name, "", "", "", "", 0, 5, driverStatus.get(name));
        }

        @Override
        public int countMachineActiveTasks(String machineCode) {
            return (int) tasks.values().stream()
                    .filter(t -> machineCode.equals(t.machineCode()))
                    .filter(t -> DispatchRules.isActive(t.status()))
                    .count();
        }

        // 单元测试口径：任何有效占用（已派单/作业中）即视为当前占用；
        // 未来预约不污染当前状态的时间感知语义由真实 MySQL 集成测试覆盖。
        @Override
        public boolean machineOccupiedNow(String machineCode, LocalDateTime now) {
            return tasks.values().stream()
                    .filter(t -> machineCode.equals(t.machineCode()))
                    .anyMatch(t -> DispatchRules.isActive(t.status()));
        }

        @Override
        public boolean driverOccupiedNow(String driverName, LocalDateTime now) {
            return tasks.values().stream()
                    .filter(t -> driverName.equals(t.driverName()))
                    .anyMatch(t -> DispatchRules.isActive(t.status()));
        }

        @Override
        public boolean driverHasOtherActiveTask(String driverName, long excludeTaskId) {
            return tasks.values().stream()
                    .filter(t -> !t.id().equals(String.valueOf(excludeTaskId)))
                    .filter(t -> driverName.equals(t.driverName()))
                    .anyMatch(t -> DispatchRules.isActive(t.status()));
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

        @Override
        public void setMachineStatus(String machineCode, String status, String currentTask) {
            if (machineCode != null) {
                machineStatus.put(machineCode, status);
            }
        }

        @Override
        public void setDriverStatus(String driverName, String status) {
            if (driverName != null) {
                driverStatus.put(driverName, status);
            }
        }

        @Override
        public DispatchLog findLogByScope(long taskId, String action, String idempotencyKey) {
            if (idempotencyKey == null) {
                return null;
            }
            return keyIndex.get(scopeKey(taskId, action, idempotencyKey));
        }

        private static String scopeKey(long taskId, String action, String key) {
            return taskId + "|" + action + "|" + key;
        }

        @Override
        public void insertLog(long taskId, String action, String from, String to, String machineCode,
                              String driverName, LocalDateTime start, LocalDateTime end,
                              String idempotencyKey, String detail) {
            if (idempotencyKey != null && keyIndex.containsKey(scopeKey(taskId, action, idempotencyKey))) {
                throw new org.springframework.dao.DuplicateKeyException("dup scope " + scopeKey(taskId, action, idempotencyKey));
            }
            DispatchLog log = new DispatchLog(String.valueOf(++logSeq), String.valueOf(taskId), action,
                    from, to, machineCode, driverName,
                    start == null ? null : start.format(F), end == null ? null : end.format(F),
                    detail, LocalDateTime.now().format(F));
            logs.add(log);
            if (idempotencyKey != null) {
                keyIndex.put(scopeKey(taskId, action, idempotencyKey), log);
            }
        }

        @Override
        public List<DispatchLog> logsByTask(long taskId) {
            return logs.stream().filter(l -> l.taskId().equals(String.valueOf(taskId))).toList();
        }
    }
}
