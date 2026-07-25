package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.*;
import com.example.cyfarmsched.repository.DashboardRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Service
public class DispatchService {

    private static final DateTimeFormatter[] PARSERS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    };

    private final DashboardRepository repo;

    public DispatchService(DashboardRepository repo) {
        this.repo = repo;
    }

    // -------------------- 看板聚合（保持原响应结构） --------------------
    public Map<String, Object> overview() {
        return Map.of(
                "items", repo.findAll(),
                "machines", repo.machines(),
                "tasks", repo.tasks(),
                "tracks", repo.tracks(),
                "records", repo.records(),
                "maintenance", repo.reminders(),
                "drivers", repo.drivers(),
                "board", repo.board(),
                "stats", repo.stats());
    }

    // -------------------- 任务新建 / 编辑 --------------------
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask createTask(Map<String, Object> body) {
        String type = requireText(body, "type");
        String field = requireText(body, "field");
        double areaMu = requireNumber(body, "areaMu");
        double hours = requireNumber(body, "estimatedHours");
        String priority = optText(body, "priority", "中");
        LocalDateTime start = parseTime(requireText(body, "windowStart"));
        LocalDateTime end = parseTime(requireText(body, "windowEnd"));

        DispatchRules.assertQuantities(areaMu, hours);
        DispatchRules.assertWindow(start, end);

        long id = repo.insertTask(type, field, areaMu, hours, AppConstants.TASK_PENDING, priority, start, end);
        repo.insertLog(id, "CREATE", null, AppConstants.TASK_PENDING, null, null, start, end,
                null, "新建任务：" + type + " · " + field);
        return repo.findTask(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask updateTask(long id, Map<String, Object> body) {
        FarmTask task = lockOrThrow(id);
        if (AppConstants.TASK_DONE.equals(task.status()) || AppConstants.TASK_CANCELLED.equals(task.status())) {
            throw new BusinessException("TASK_LOCKED", "已完成或已取消的任务不可编辑");
        }
        String type = optText(body, "type", task.type());
        String field = optText(body, "field", task.field());
        double areaMu = body.containsKey("areaMu") ? requireNumber(body, "areaMu") : task.areaMu();
        double hours = body.containsKey("estimatedHours") ? requireNumber(body, "estimatedHours") : task.estimatedHours();
        String priority = optText(body, "priority", task.priority());
        LocalDateTime start = body.containsKey("windowStart") ? parseTime(requireText(body, "windowStart")) : parseTime(task.windowStart());
        LocalDateTime end = body.containsKey("windowEnd") ? parseTime(requireText(body, "windowEnd")) : parseTime(task.windowEnd());

        DispatchRules.assertQuantities(areaMu, hours);
        DispatchRules.assertWindow(start, end);

        // 若任务已指派资源，编辑时间窗需重新校验冲突（锁资源后判定）
        if (task.machineCode() != null) {
            repo.lockResources(task.machineCode(), task.driverName());
            assertNoConflict(task.machineCode(), task.driverName(), start, end, id);
        }
        repo.updateTaskBasics(id, type, field, areaMu, hours, priority, start, end);
        repo.insertLog(id, "UPDATE", task.status(), task.status(), task.machineCode(), task.driverName(),
                start, end, null, "编辑任务基础信息");
        return repo.findTask(id);
    }

    // -------------------- 时间窗推荐 --------------------
    public Recommendation recommend(long taskId) {
        FarmTask task = mustFind(taskId);
        LocalDateTime start = parseTime(task.windowStart());
        LocalDateTime end = parseTime(task.windowEnd());
        // 按时间窗推荐：只要在本任务时间窗内无重叠占用即可推荐，
        // 不因某资源在其它“非重叠”窗口已派单而被排除；仅排除粘性不可用（维修中/休息）。
        List<Machine> machines = repo.machines().stream()
                .filter(m -> !AppConstants.MACHINE_REPAIR.equals(m.status()))
                .filter(m -> repo.countMachineConflicts(m.code(), start, end, taskId) == 0)
                .toList();
        List<Driver> drivers = repo.drivers().stream()
                .filter(d -> !AppConstants.DRIVER_RESTING.equals(d.status()))
                .filter(d -> repo.countDriverConflicts(d.name(), start, end, taskId) == 0)
                .toList();
        return new Recommendation(machines, drivers);
    }

    // -------------------- 派单 / 改派 --------------------
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask dispatch(long taskId, Map<String, Object> body) {
        String idemKey = optText(body, "idempotencyKey", null);
        String machineCode = requireText(body, "machineCode");
        String driverName = requireText(body, "driverName");
        return doDispatch(taskId, machineCode, driverName, idemKey);
    }

    /**
     * 派单/改派的核心逻辑，不带事务注解，必须在调用方的事务内执行。
     * 供单条派单与批量方案提交复用，保证批量提交是单事务原子操作。
     */
    FarmTask doDispatch(long taskId, String machineCode, String driverName, String idemKey) {
        if (machineCode == null || machineCode.isBlank()) {
            throw new BusinessException("MISSING_FIELD", "缺少必填字段：machineCode");
        }
        if (driverName == null || driverName.isBlank()) {
            throw new BusinessException("MISSING_FIELD", "缺少必填字段：driverName");
        }
        // 锁任务行，串行化同一任务上的并发操作
        FarmTask task = lockOrThrow(taskId);
        boolean reassign = DispatchRules.isReassignable(task.status());
        String action = reassign ? "REASSIGN" : "DISPATCH";

        // 幂等：作用域 (taskId, action, key)。仅当同一具体动作重放才返回当前状态；
        // 派单转改派（action 从 DISPATCH 变为 REASSIGN）不再被静默重放，
        // 复合唯一约束也会在真正写入时区分二者。
        FarmTask replayed = replayGuard(idemKey, taskId, action);
        if (replayed != null) {
            return replayed;
        }

        // 无效资源校验（存在性 + 可用性）
        assertResourceUsable(machineCode, driverName);

        // 非改派场景校验状态流转（待派单 -> 已派单）；改派保持状态不变
        if (!reassign) {
            DispatchRules.assertTransition(task.status(), AppConstants.TASK_DISPATCHED);
        }

        // 按全局一致顺序一次性锁定新旧资源，避免两任务交换资源时相互等待造成死锁与半交换
        repo.lockResourcesOrdered(
                java.util.Arrays.asList(machineCode, task.machineCode()),
                java.util.Arrays.asList(driverName, task.driverName()));

        LocalDateTime start = parseTime(task.windowStart());
        LocalDateTime end = parseTime(task.windowEnd());
        assertNoConflict(machineCode, driverName, start, end, taskId);

        String oldMachine = task.machineCode();
        String oldDriver = task.driverName();
        // 改派保持原状态（已派单仍已派单、作业中仍作业中）
        String targetStatus = reassign ? task.status() : AppConstants.TASK_DISPATCHED;

        repo.updateTaskAssignment(taskId, targetStatus, machineCode, driverName);

        // 新资源按当前是否占用重算状态（未来预约不置为作业中）
        recomputeMachineStatus(machineCode, task.type());
        recomputeDriverStatus(driverName);

        // 改派释放旧资源（仅当换了资源），按有效占用重算，绝不误置或覆盖粘性状态
        if (reassign && oldMachine != null && !oldMachine.equals(machineCode)) {
            recomputeMachineStatus(oldMachine, "可派单");
        }
        if (reassign && oldDriver != null && !oldDriver.equals(driverName)) {
            recomputeDriverStatus(oldDriver);
        }

        writeLog(taskId, action, task.status(), targetStatus, machineCode, driverName,
                start, end, idemKey, (reassign ? "改派至 " : "派单至 ") + machineCode + " / " + driverName);
        return repo.findTask(taskId);
    }

    // -------------------- 开工 --------------------
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask start(long taskId, Map<String, Object> body) {
        String idemKey = optText(body, "idempotencyKey", null);
        FarmTask task = lockOrThrow(taskId);
        FarmTask replayed = replayGuard(idemKey, taskId, "START");
        if (replayed != null) {
            return replayed;
        }
        DispatchRules.assertTransition(task.status(), AppConstants.TASK_WORKING);
        repo.lockResources(task.machineCode(), task.driverName());
        repo.updateTaskStatus(taskId, AppConstants.TASK_WORKING);
        recomputeMachineStatus(task.machineCode(), task.type());
        recomputeDriverStatus(task.driverName());
        writeLog(taskId, "START", task.status(), AppConstants.TASK_WORKING, task.machineCode(), task.driverName(),
                null, null, idemKey, "任务开工");
        return repo.findTask(taskId);
    }

    // -------------------- 完工 --------------------
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask complete(long taskId, Map<String, Object> body) {
        String idemKey = optText(body, "idempotencyKey", null);
        FarmTask task = lockOrThrow(taskId);
        FarmTask replayed = replayGuard(idemKey, taskId, "COMPLETE");
        if (replayed != null) {
            return replayed;
        }
        DispatchRules.assertTransition(task.status(), AppConstants.TASK_DONE);
        repo.lockResources(task.machineCode(), task.driverName());
        repo.updateTaskStatus(taskId, AppConstants.TASK_DONE);
        // 该任务已不再占用资源，按其余有效占用重算
        recomputeMachineStatus(task.machineCode(), "可派单");
        recomputeDriverStatus(task.driverName());
        writeLog(taskId, "COMPLETE", task.status(), AppConstants.TASK_DONE, task.machineCode(), task.driverName(),
                null, null, idemKey, "任务完成");
        return repo.findTask(taskId);
    }

    // -------------------- 取消 --------------------
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask cancel(long taskId, Map<String, Object> body) {
        String idemKey = optText(body, "idempotencyKey", null);
        FarmTask task = lockOrThrow(taskId);
        FarmTask replayed = replayGuard(idemKey, taskId, "CANCEL");
        if (replayed != null) {
            return replayed;
        }
        DispatchRules.assertTransition(task.status(), AppConstants.TASK_CANCELLED);
        repo.lockResources(task.machineCode(), task.driverName());
        repo.updateTaskStatus(taskId, AppConstants.TASK_CANCELLED);
        recomputeMachineStatus(task.machineCode(), "可派单");
        recomputeDriverStatus(task.driverName());
        writeLog(taskId, "CANCEL", task.status(), AppConstants.TASK_CANCELLED, task.machineCode(), task.driverName(),
                null, null, idemKey, optText(body, "reason", "任务取消"));
        return repo.findTask(taskId);
    }

    // -------------------- 调度历史 --------------------
    public List<DispatchLog> history(Long taskId) {
        return taskId == null ? repo.allLogs() : repo.logsByTask(taskId);
    }

    /**
     * 将一个「已派单」任务回退为「待派单」并按当前占用重算资源，用于批量方案撤销。
     * 无事务注解，必须在调用方事务内执行。
     */
    void doCancelToPending(long taskId, String reason) {
        FarmTask task = lockOrThrow(taskId);
        if (!AppConstants.TASK_DISPATCHED.equals(task.status())) {
            return; // 仅回退已派单；其它状态不处理
        }
        String oldMachine = task.machineCode();
        String oldDriver = task.driverName();
        repo.lockResourcesOrdered(java.util.Arrays.asList(oldMachine), java.util.Arrays.asList(oldDriver));
        repo.updateTaskAssignment(taskId, AppConstants.TASK_PENDING, null, null);
        recomputeMachineStatus(oldMachine, "可派单");
        recomputeDriverStatus(oldDriver);
        writeLog(taskId, "CANCEL", AppConstants.TASK_DISPATCHED, AppConstants.TASK_PENDING,
                oldMachine, oldDriver, null, null, null, reason);
    }

    // ==================== 内部辅助 ====================

    /**
     * 幂等重放守卫：幂等键的作用域为 (task_id, action, key)。
     * 若在本任务、本操作族（allowedActions）内已存在同键历史，则视为重放，直接返回当前任务状态；
     * 不同任务或不同动作可复用同键，互不影响，因此这里不再报冲突。
     */
    private FarmTask replayGuard(String idemKey, long taskId, String... allowedActions) {
        if (idemKey == null) {
            return null;
        }
        for (String action : allowedActions) {
            if (repo.findLogByScope(taskId, action, idemKey) != null) {
                return repo.findTask(taskId);
            }
        }
        return null;
    }

    /** 资源可用性校验：农机/驾驶员必须存在，且不处于粘性不可用态（维修中/休息）。 */
    private void assertResourceUsable(String machineCode, String driverName) {
        Machine machine = repo.findMachineByCode(machineCode);
        if (machine == null) {
            throw new BusinessException("MACHINE_NOT_FOUND", "农机不存在：" + machineCode);
        }
        if (AppConstants.MACHINE_REPAIR.equals(machine.status())) {
            throw new BusinessException("MACHINE_UNAVAILABLE", "农机维修中，不能派单：" + machineCode);
        }
        Driver driver = repo.findDriverByName(driverName);
        if (driver == null) {
            throw new BusinessException("DRIVER_NOT_FOUND", "驾驶员不存在：" + driverName);
        }
        if (AppConstants.DRIVER_RESTING.equals(driver.status())) {
            throw new BusinessException("DRIVER_UNAVAILABLE", "驾驶员休息中，不能派单：" + driverName);
        }
    }

    private void assertNoConflict(String machineCode, String driverName,
                                  LocalDateTime start, LocalDateTime end, long excludeId) {
        if (machineCode != null && repo.countMachineConflicts(machineCode, start, end, excludeId) > 0) {
            throw new BusinessException("MACHINE_CONFLICT", "农机 " + machineCode + " 在该时间窗已有派单，存在冲突");
        }
        if (driverName != null && repo.countDriverConflicts(driverName, start, end, excludeId) > 0) {
            throw new BusinessException("DRIVER_CONFLICT", "驾驶员 " + driverName + " 在该时间窗已有派单，存在冲突");
        }
    }

    /**
     * 按“当前是否正在占用”重算农机状态，绝不覆盖维修中（粘性）：
     * 有作业中任务、或有已派单任务且时间窗覆盖当前时刻 -> 作业中；
     * 仅有未来时间窗的已派单预约（尚未到窗口）不算当前占用 -> 空闲，避免污染当前状态与看板。
     */
    private void recomputeMachineStatus(String machineCode, String currentTaskWhenBusy) {
        if (machineCode == null) {
            return;
        }
        Machine machine = repo.findMachineByCode(machineCode);
        if (machine == null || AppConstants.MACHINE_REPAIR.equals(machine.status())) {
            return; // 维修中为粘性状态，不被调度覆盖
        }
        if (repo.machineOccupiedNow(machineCode, LocalDateTime.now())) {
            repo.setMachineStatus(machineCode, AppConstants.MACHINE_WORKING, currentTaskWhenBusy);
        } else {
            repo.setMachineStatus(machineCode, AppConstants.MACHINE_IDLE, "可派单");
        }
    }

    /**
     * 按“当前是否正在占用”重算驾驶员状态，绝不覆盖休息（粘性）：
     * 有作业中任务或时间窗覆盖当前时刻的已派单任务 -> 在岗；否则（含仅未来预约）-> 可派单。
     */
    private void recomputeDriverStatus(String driverName) {
        if (driverName == null) {
            return;
        }
        Driver driver = repo.findDriverByName(driverName);
        if (driver == null || AppConstants.DRIVER_RESTING.equals(driver.status())) {
            return; // 休息为粘性状态，不被调度覆盖
        }
        boolean busy = repo.driverOccupiedNow(driverName, LocalDateTime.now());
        repo.setDriverStatus(driverName, busy ? AppConstants.DRIVER_ON_DUTY : AppConstants.DRIVER_AVAILABLE);
    }

    private void writeLog(long taskId, String action, String from, String to, String machineCode,
                          String driverName, LocalDateTime start, LocalDateTime end, String idemKey, String detail) {
        try {
            repo.insertLog(taskId, action, from, to, machineCode, driverName, start, end, idemKey, detail);
        } catch (DuplicateKeyException e) {
            // 并发重复提交：幂等键唯一约束兜底
            throw new BusinessException("DUPLICATE_REQUEST", "重复的调度请求已被忽略");
        }
    }

    private FarmTask lockOrThrow(long id) {
        FarmTask task = repo.lockTask(id);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在：" + id);
        }
        return task;
    }

    private FarmTask mustFind(long id) {
        FarmTask task = repo.findTask(id);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在：" + id);
        }
        return task;
    }

    private static String requireText(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null || v.toString().isBlank()) {
            throw new BusinessException("MISSING_FIELD", "缺少必填字段：" + key);
        }
        return v.toString().trim();
    }

    private static String optText(Map<String, Object> body, String key, String fallback) {
        Object v = body.get(key);
        return (v == null || v.toString().isBlank()) ? fallback : v.toString().trim();
    }

    private static double requireNumber(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null) {
            throw new BusinessException("MISSING_FIELD", "缺少必填字段：" + key);
        }
        try {
            return Double.parseDouble(v.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException("INVALID_NUMBER", "字段 " + key + " 必须为数字");
        }
    }

    private static LocalDateTime parseTime(String text) {
        String v = text.trim();
        for (DateTimeFormatter f : PARSERS) {
            try {
                return LocalDateTime.parse(v, f);
            } catch (Exception ignored) {
                // try next pattern
            }
        }
        throw new BusinessException("INVALID_TIME", "无法解析时间：" + text);
    }
}
