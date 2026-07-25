package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.logger.AppLogger;
import com.example.cyfarmsched.model.*;
import com.example.cyfarmsched.repository.DriverRepository;
import com.example.cyfarmsched.repository.MachineRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class TaskService {
    private static final Logger log = AppLogger.getLogger(TaskService.class);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TaskRepository taskRepo;
    private final MachineRepository machineRepo;
    private final DriverRepository driverRepo;

    public TaskService(TaskRepository taskRepo, MachineRepository machineRepo, DriverRepository driverRepo) {
        this.taskRepo = taskRepo;
        this.machineRepo = machineRepo;
        this.driverRepo = driverRepo;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask createTask(TaskRequest req) {
        validateTaskRequest(req);

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            FarmTask existing = taskRepo.findByIdempotencyKey(req.idempotencyKey());
            if (existing != null) {
                log.info("idempotent create, returning existing task {}", existing.id());
                return existing;
            }
        }

        Long id = taskRepo.insert(req);
        FarmTask task = taskRepo.findById(id);
        taskRepo.insertHistory(new DispatchHistory(null, id, AppConstants.ACTION_CREATE,
                null, AppConstants.TASK_PENDING, null, null, "系统",
                "新建任务: " + req.type() + " " + req.field() + " " + req.areaMu() + "亩",
                req.idempotencyKey(), null));
        log.info("task created: id={}, type={}, field={}", id, req.type(), req.field());
        return task;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FarmTask updateTask(Long id, TaskRequest req) {
        validateTaskRequest(req);
        FarmTask existing = taskRepo.lockForUpdate(id);
        if (!AppConstants.TASK_PENDING.equals(existing.status())) {
            throw BusinessException.invalidState("仅待派单状态的任务可编辑");
        }
        int updated = taskRepo.updatePending(id, req);
        if (updated == 0) {
            throw BusinessException.invalidState("任务更新失败，状态可能已变更");
        }
        FarmTask task = taskRepo.findById(id);
        taskRepo.insertHistory(new DispatchHistory(null, id, AppConstants.ACTION_UPDATE,
                existing.status(), task.status(), null, null, "系统",
                "编辑任务: " + req.type() + " " + req.field(), null, null));
        log.info("task updated: id={}", id);
        return task;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteTask(Long id) {
        FarmTask task = taskRepo.lockForUpdate(id);
        if (!AppConstants.TASK_PENDING.equals(task.status()) && !AppConstants.TASK_CANCELLED.equals(task.status())) {
            throw BusinessException.invalidState("仅待派单或已取消的任务可删除");
        }
        taskRepo.delete(id);
        log.info("task deleted: id={}", id);
    }

    public ResourceAvailability recommendResources(Long taskId, String plannedStart, String plannedEnd) {
        taskRepo.findById(taskId);
        LocalDateTime start = parseDateTime(plannedStart);
        LocalDateTime end = parseDateTime(plannedEnd);
        if (!end.isAfter(start)) {
            throw BusinessException.invalidParam("计划结束时间必须晚于开始时间");
        }
        List<Machine> machines = machineRepo.findAvailableForWindow(start, end);
        List<Driver> drivers = driverRepo.findAvailableForWindow(start, end);
        log.info("recommendation for task {}: {} machines, {} drivers available", taskId, machines.size(), drivers.size());
        return new ResourceAvailability(machines, drivers);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> confirmDispatch(Long taskId, DispatchRequest req) {
        FarmTask task = taskRepo.lockForUpdate(taskId);

        String idemKey = req.idempotencyKey();
        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(taskId, AppConstants.ACTION_DISPATCH, idemKey);
            if (prev != null) {
                return Map.of("taskId", taskId, "status", task.status(),
                        "machineCode", task.machineCode() != null ? task.machineCode() : "",
                        "driverName", task.driverName() != null ? task.driverName() : "",
                        "idempotent", true, "message", "派单成功（幂等返回）");
            }
        }

        if (!AppConstants.TASK_PENDING.equals(task.status())) {
            throw BusinessException.invalidState("当前任务状态(" + task.status() + ")不允许派单");
        }

        LocalDateTime start = parseDateTime(req.plannedStart());
        LocalDateTime end = parseDateTime(req.plannedEnd());
        if (!end.isAfter(start)) {
            throw BusinessException.invalidParam("计划结束时间必须晚于开始时间");
        }

        taskRepo.lockMachineForUpdate(req.machineCode());
        taskRepo.lockDriverForUpdate(req.driverName());

        validateResourceAvailable("machine_code", req.machineCode(), start, end, taskId);
        validateResourceAvailable("driver_name", req.driverName(), start, end, taskId);

        String fromStatus = task.status();
        int updated = taskRepo.assignResources(taskId, req);
        if (updated == 0) {
            throw BusinessException.conflict("派单失败，任务状态可能已被其他操作变更");
        }

        taskRepo.insertHistory(new DispatchHistory(null, taskId, AppConstants.ACTION_DISPATCH,
                fromStatus, AppConstants.TASK_DISPATCHED, req.machineCode(), req.driverName(),
                "调度员", req.remark(), idemKey, null));

        log.info("task {} dispatched: machine={}, driver={}", taskId, req.machineCode(), req.driverName());
        return Map.of("taskId", taskId, "status", AppConstants.TASK_DISPATCHED,
                "machineCode", req.machineCode(), "driverName", req.driverName(),
                "idempotent", false, "message", "派单成功");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> reassignTask(Long taskId, DispatchRequest req) {
        FarmTask task = taskRepo.lockForUpdate(taskId);

        String idemKey = req.idempotencyKey();
        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(taskId, AppConstants.ACTION_REASSIGN, idemKey);
            if (prev != null) {
                return Map.of("taskId", taskId, "status", task.status(),
                        "machineCode", task.machineCode() != null ? task.machineCode() : "",
                        "driverName", task.driverName() != null ? task.driverName() : "",
                        "idempotent", true, "message", "改派成功（幂等返回）");
            }
        }

        if (!AppConstants.TASK_DISPATCHED.equals(task.status()) && !AppConstants.TASK_IN_PROGRESS.equals(task.status())) {
            throw BusinessException.invalidState("仅已派单或作业中的任务可改派");
        }

        LocalDateTime start = parseDateTime(req.plannedStart() != null ? req.plannedStart() : task.plannedStart());
        LocalDateTime end = parseDateTime(req.plannedEnd() != null ? req.plannedEnd() : task.plannedEnd());

        String newMachine = req.machineCode() != null ? req.machineCode() : task.machineCode();
        String newDriver = req.driverName() != null ? req.driverName() : task.driverName();

        if (req.machineCode() != null) {
            taskRepo.lockMachineForUpdate(newMachine);
            validateResourceAvailable("machine_code", newMachine, start, end, taskId);
        }
        if (req.driverName() != null) {
            taskRepo.lockDriverForUpdate(newDriver);
            validateResourceAvailable("driver_name", newDriver, start, end, taskId);
        }

        String oldMachine = task.machineCode();
        String oldDriver = task.driverName();
        int updated = taskRepo.reassignResources(taskId, new DispatchRequest(
                newMachine, newDriver, formatDateTime(start), formatDateTime(end), null, req.remark()));
        if (updated == 0) {
            throw BusinessException.conflict("改派失败，任务状态可能已被变更");
        }

        if (oldMachine != null && !oldMachine.equals(newMachine)) {
            releaseMachineIfNoActiveTask(oldMachine, taskId);
        }
        if (oldDriver != null && !oldDriver.equals(newDriver)) {
            releaseDriverIfNoActiveTask(oldDriver, taskId);
        }

        taskRepo.insertHistory(new DispatchHistory(null, taskId, AppConstants.ACTION_REASSIGN,
                task.status(), task.status(), newMachine, newDriver, "调度员",
                "改派: " + (oldMachine != null ? oldMachine : "") + "→" + newMachine + " / " +
                        (oldDriver != null ? oldDriver : "") + "→" + newDriver, idemKey, null));

        log.info("task {} reassigned: machine={}, driver={}", taskId, newMachine, newDriver);
        return Map.of("taskId", taskId, "status", task.status(),
                "machineCode", newMachine, "driverName", newDriver, "message", "改派成功");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> startTask(Long taskId, ActionRequest req) {
        FarmTask task = taskRepo.lockForUpdate(taskId);

        String idemKey = req != null ? req.idempotencyKey() : null;
        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(taskId, AppConstants.ACTION_START, idemKey);
            if (prev != null) {
                return Map.of("taskId", taskId, "status", task.status(),
                        "idempotent", true, "message", "已开工（幂等返回）");
            }
        }

        if (!AppConstants.TASK_DISPATCHED.equals(task.status())) {
            throw BusinessException.invalidState("仅已派单状态的任务可开工");
        }

        if (task.machineCode() != null) {
            taskRepo.lockMachineForUpdate(task.machineCode());
        }
        if (task.driverName() != null) {
            taskRepo.lockDriverForUpdate(task.driverName());
        }

        int updated = taskRepo.transitionStatus(taskId, AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS);
        if (updated == 0) {
            throw BusinessException.conflict("开工失败，任务状态可能已被变更");
        }
        if (task.machineCode() != null) {
            machineRepo.updateStatus(task.machineCode(), AppConstants.STATUS_WORKING);
        }
        if (task.driverName() != null) {
            driverRepo.updateStatus(task.driverName(), AppConstants.STATUS_WORKING);
        }
        taskRepo.insertHistory(new DispatchHistory(null, taskId, AppConstants.ACTION_START,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_IN_PROGRESS,
                task.machineCode(), task.driverName(), "驾驶员", "开始作业", idemKey, null));
        log.info("task {} started", taskId);
        return Map.of("taskId", taskId, "status", AppConstants.TASK_IN_PROGRESS,
                "idempotent", false, "message", "已开工");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> completeTask(Long taskId, ActionRequest req) {
        FarmTask task = taskRepo.lockForUpdate(taskId);

        String idemKey = req != null ? req.idempotencyKey() : null;
        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(taskId, AppConstants.ACTION_COMPLETE, idemKey);
            if (prev != null) {
                return Map.of("taskId", taskId, "status", task.status(),
                        "idempotent", true, "message", "作业已完成（幂等返回）");
            }
        }

        if (!AppConstants.TASK_IN_PROGRESS.equals(task.status()) && !AppConstants.TASK_DISPATCHED.equals(task.status())) {
            throw BusinessException.invalidState("仅作业中或已派单状态的任务可完工");
        }
        String fromStatus = task.status();

        if (task.machineCode() != null) {
            taskRepo.lockMachineForUpdate(task.machineCode());
        }
        if (task.driverName() != null) {
            taskRepo.lockDriverForUpdate(task.driverName());
        }

        int updated = taskRepo.transitionStatusMulti(taskId,
                List.of(AppConstants.TASK_IN_PROGRESS, AppConstants.TASK_DISPATCHED), AppConstants.TASK_COMPLETED);
        if (updated == 0) {
            throw BusinessException.conflict("完工失败，任务状态可能已被变更");
        }

        if (task.machineCode() != null) {
            releaseMachineIfNoActiveTask(task.machineCode(), taskId);
        }
        if (task.driverName() != null) {
            releaseDriverIfNoActiveTask(task.driverName(), taskId);
        }

        taskRepo.insertHistory(new DispatchHistory(null, taskId, AppConstants.ACTION_COMPLETE,
                fromStatus, AppConstants.TASK_COMPLETED,
                task.machineCode(), task.driverName(), "驾驶员", "作业完成", idemKey, null));
        log.info("task {} completed", taskId);
        return Map.of("taskId", taskId, "status", AppConstants.TASK_COMPLETED,
                "idempotent", false, "message", "作业已完成");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> cancelTask(Long taskId, ActionRequest req) {
        FarmTask task = taskRepo.lockForUpdate(taskId);

        String idemKey = req != null ? req.idempotencyKey() : null;
        String remark = req != null ? req.remark() : null;

        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(taskId, AppConstants.ACTION_CANCEL, idemKey);
            if (prev != null) {
                return Map.of("taskId", taskId, "status", task.status(),
                        "idempotent", true, "message", "任务已取消（幂等返回）");
            }
        }

        if (!AppConstants.TASK_PENDING.equals(task.status()) && !AppConstants.TASK_DISPATCHED.equals(task.status())) {
            throw BusinessException.invalidState("仅待派单或已派单状态的任务可取消");
        }
        String fromStatus = task.status();

        if (task.machineCode() != null) {
            taskRepo.lockMachineForUpdate(task.machineCode());
        }
        if (task.driverName() != null) {
            taskRepo.lockDriverForUpdate(task.driverName());
        }

        int updated = taskRepo.transitionStatusMulti(taskId,
                List.of(AppConstants.TASK_PENDING, AppConstants.TASK_DISPATCHED), AppConstants.TASK_CANCELLED);
        if (updated == 0) {
            throw BusinessException.conflict("取消失败，任务状态可能已被变更");
        }

        if (task.machineCode() != null) {
            releaseMachineIfNoActiveTask(task.machineCode(), taskId);
        }
        if (task.driverName() != null) {
            releaseDriverIfNoActiveTask(task.driverName(), taskId);
        }

        taskRepo.insertHistory(new DispatchHistory(null, taskId, AppConstants.ACTION_CANCEL,
                fromStatus, AppConstants.TASK_CANCELLED,
                task.machineCode(), task.driverName(), "调度员",
                remark != null && !remark.isBlank() ? remark : "任务取消", idemKey, null));
        log.info("task {} cancelled", taskId);
        return Map.of("taskId", taskId, "status", AppConstants.TASK_CANCELLED,
                "idempotent", false, "message", "任务已取消");
    }

    // ========== Batch Reschedule ==========

    public Map<String, Object> previewBatchReschedule(String machineCode, String driverName) {
        if ((machineCode == null || machineCode.isBlank()) && (driverName == null || driverName.isBlank())) {
            throw BusinessException.invalidParam("必须指定故障农机或请假驾驶员");
        }

        List<FarmTask> affectedTasks;
        String resourceType;
        String resourceValue;

        if (machineCode != null && !machineCode.isBlank()) {
            resourceType = "machine";
            resourceValue = machineCode;
            affectedTasks = taskRepo.findActiveTasksByMachine(machineCode);
        } else {
            resourceType = "driver";
            resourceValue = driverName;
            affectedTasks = taskRepo.findActiveTasksByDriver(driverName);
        }

        log.info("batch reschedule preview: {}={}, {} affected tasks", resourceType, resourceValue, affectedTasks.size());

        List<Map<String, Object>> taskPlans = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();
        boolean allResolvable = true;

        for (FarmTask task : affectedTasks) {
            LocalDateTime start = parseDateTime(task.plannedStart());
            LocalDateTime end = parseDateTime(task.plannedEnd());

            List<Machine> altMachines;
            List<Driver> altDrivers;

            String oldMachine = task.machineCode();
            String oldDriver = task.driverName();

            if ("machine".equals(resourceType)) {
                altMachines = machineRepo.findAvailableForWindow(start, end);
                altDrivers = driverRepo.findAvailableForWindow(start, end);
            } else {
                altMachines = machineRepo.findAvailableForWindow(start, end);
                altDrivers = driverRepo.findAvailableForWindow(start, end);
            }

            Map<String, Object> plan = new LinkedHashMap<>();
            plan.put("taskId", task.id());
            plan.put("type", task.type());
            plan.put("field", task.field());
            plan.put("areaMu", task.areaMu());
            plan.put("oldMachine", oldMachine);
            plan.put("oldDriver", oldDriver);
            plan.put("window", formatDateTime(start) + " ~ " + formatDateTime(end));
            plan.put("alternativeMachines", altMachines);
            plan.put("alternativeDrivers", altDrivers);

            boolean canResolve;
            if ("machine".equals(resourceType)) {
                canResolve = !altMachines.isEmpty();
                plan.put("recommendedMachine", altMachines.isEmpty() ? null : altMachines.get(0).code());
                plan.put("recommendedDriver", oldDriver);
            } else {
                canResolve = !altDrivers.isEmpty();
                plan.put("recommendedMachine", oldMachine);
                plan.put("recommendedDriver", altDrivers.isEmpty() ? null : altDrivers.get(0).name());
            }

            if (!canResolve) {
                allResolvable = false;
                conflicts.add("任务#" + task.id() + "(" + task.type() + " " + task.field() + ") 无可用替代" +
                        ("machine".equals(resourceType) ? "农机" : "驾驶员"));
            }

            taskPlans.add(plan);
        }

        return Map.of(
                "resourceType", resourceType,
                "resourceValue", resourceValue,
                "affectedCount", affectedTasks.size(),
                "allResolvable", allResolvable,
                "conflicts", conflicts,
                "tasks", taskPlans);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> executeBatchReschedule(String machineCode, String driverName,
                                                      List<Map<String, Object>> assignments,
                                                      String idemKey) {
        if (idemKey != null && !idemKey.isBlank()) {
            DispatchHistory prev = taskRepo.findHistoryByIdempotencyKey(-1L, "批量重排", idemKey);
            if (prev != null) {
                return Map.of("idempotent", true, "message", "批量重排已完成（幂等返回）");
            }
        }

        if ((machineCode == null || machineCode.isBlank()) && (driverName == null || driverName.isBlank())) {
            throw BusinessException.invalidParam("必须指定故障农机或请假驾驶员");
        }

        String resourceType = (machineCode != null && !machineCode.isBlank()) ? "machine" : "driver";
        String resourceValue = "machine".equals(resourceType) ? machineCode : driverName;

        List<FarmTask> affectedTasks;
        if ("machine".equals(resourceType)) {
            affectedTasks = taskRepo.findActiveTasksByMachine(machineCode);
        } else {
            affectedTasks = taskRepo.findActiveTasksByDriver(driverName);
        }

        if (assignments == null || assignments.size() != affectedTasks.size()) {
            throw BusinessException.invalidParam("分配方案数量与受影响任务数不匹配");
        }

        Map<Long, Map<String, Object>> assignmentMap = new HashMap<>();
        for (Map<String, Object> a : assignments) {
            Long tid = ((Number) a.get("taskId")).longValue();
            assignmentMap.put(tid, a);
        }

        List<Map<String, Object>> results = new ArrayList<>();

        for (FarmTask task : affectedTasks) {
            FarmTask locked = taskRepo.lockForUpdate(task.id());

            if (!AppConstants.TASK_DISPATCHED.equals(locked.status()) && !AppConstants.TASK_IN_PROGRESS.equals(locked.status())) {
                throw BusinessException.conflict("任务#" + locked.id() + " 状态已变更为 " + locked.status() + "，批量重排终止");
            }

            Map<String, Object> plan = assignmentMap.get(locked.id());
            if (plan == null) {
                throw BusinessException.invalidParam("缺少任务#" + locked.id() + "的分配方案");
            }

            String newMachine = (String) plan.getOrDefault("machineCode", locked.machineCode());
            String newDriver = (String) plan.getOrDefault("driverName", locked.driverName());

            LocalDateTime start = parseDateTime(locked.plannedStart());
            LocalDateTime end = parseDateTime(locked.plannedEnd());

            if ("machine".equals(resourceType)) {
                newMachine = (String) plan.get("machineCode");
                if (newMachine == null || newMachine.isBlank()) {
                    throw BusinessException.conflict("任务#" + locked.id() + " 未指定替代农机，批量重排终止");
                }
                taskRepo.lockMachineForUpdate(newMachine);
                if (taskRepo.hasTimeWindowConflict("machine_code", newMachine, start, end, locked.id())) {
                    throw BusinessException.conflict("农机 " + newMachine + " 在任务#" + locked.id() + "时间窗内已有冲突，批量重排终止");
                }
            } else {
                newDriver = (String) plan.get("driverName");
                if (newDriver == null || newDriver.isBlank()) {
                    throw BusinessException.conflict("任务#" + locked.id() + " 未指定替代驾驶员，批量重排终止");
                }
                taskRepo.lockDriverForUpdate(newDriver);
                if (taskRepo.hasTimeWindowConflict("driver_name", newDriver, start, end, locked.id())) {
                    throw BusinessException.conflict("驾驶员 " + newDriver + " 在任务#" + locked.id() + "时间窗内已有冲突，批量重排终止");
                }
            }

            String oldMachine = locked.machineCode();
            String oldDriver = locked.driverName();

            DispatchRequest req = new DispatchRequest(
                    newMachine, newDriver,
                    locked.plannedStart(), locked.plannedEnd(), null,
                    "批量重排(" + resourceType + "=" + resourceValue + ")");

            int updated = taskRepo.reassignResources(locked.id(), req);
            if (updated == 0) {
                throw BusinessException.conflict("任务#" + locked.id() + " 改派失败，批量重排终止");
            }

            if (oldMachine != null && !oldMachine.equals(newMachine)) {
                releaseMachineIfNoActiveTask(oldMachine, locked.id());
            }
            if (oldDriver != null && !oldDriver.equals(newDriver)) {
                releaseDriverIfNoActiveTask(oldDriver, locked.id());
            }

            taskRepo.insertHistory(new DispatchHistory(null, locked.id(), "批量重排",
                    locked.status(), locked.status(), newMachine, newDriver, "调度员",
                    resourceType + "=" + resourceValue + " 中断重排", null, null));

            results.add(Map.of("taskId", locked.id(), "oldMachine", oldMachine, "newMachine", newMachine,
                    "oldDriver", oldDriver, "newDriver", newDriver));
        }

        if ("machine".equals(resourceType)) {
            machineRepo.updateStatus(machineCode, AppConstants.STATUS_REPAIR);
        } else {
            driverRepo.updateStatus(driverName, "请假");
        }

        taskRepo.insertHistory(new DispatchHistory(null, -1L, "批量重排", null, "已完成",
                "machine".equals(resourceType) ? machineCode : null,
                "driver".equals(resourceType) ? driverName : null,
                "调度员", "批量重排完成: " + resourceType + "=" + resourceValue + ", " + results.size() + "个任务", idemKey, null));

        log.info("batch reschedule completed: {}={}, {} tasks reassigned", resourceType, resourceValue, results.size());
        return Map.of("success", true, "reassignedCount", results.size(), "results", results, "message", "批量重排完成");
    }

    public List<DispatchHistory> getTaskHistory(Long taskId) {
        taskRepo.findById(taskId);
        return taskRepo.findHistoryByTaskId(taskId);
    }

    public FarmTask getTask(Long taskId) {
        return taskRepo.findById(taskId);
    }

    public List<FarmTask> listTasks() {
        return taskRepo.findAll();
    }

    private void releaseMachineIfNoActiveTask(String machineCode, Long excludeTaskId) {
        boolean hasOther = taskRepo.existsActiveTaskOnResource("machine_code", machineCode, excludeTaskId);
        if (!hasOther) {
            machineRepo.updateStatus(machineCode, AppConstants.STATUS_IDLE);
        }
    }

    private void releaseDriverIfNoActiveTask(String driverName, Long excludeTaskId) {
        boolean hasOther = taskRepo.existsActiveTaskOnResource("driver_name", driverName, excludeTaskId);
        if (!hasOther) {
            driverRepo.updateStatus(driverName, AppConstants.STATUS_IDLE);
        }
    }

    private void validateTaskRequest(TaskRequest req) {
        if (req.type() == null || req.type().isBlank()) {
            throw BusinessException.invalidParam("作业类型不能为空");
        }
        if (req.field() == null || req.field().isBlank()) {
            throw BusinessException.invalidParam("作业地块不能为空");
        }
        if (req.areaMu() <= 0) {
            throw BusinessException.invalidParam("作业面积必须大于0（单位：亩）");
        }
        if (req.estimatedHours() <= 0) {
            throw BusinessException.invalidParam("预计工时必须大于0（单位：小时）");
        }
    }

    private void validateResourceAvailable(String column, String value, LocalDateTime start, LocalDateTime end, Long excludeTaskId) {
        if (value == null || value.isBlank()) {
            throw BusinessException.invalidParam("农机和驾驶员不能为空");
        }
        if (taskRepo.hasTimeWindowConflict(column, value, start, end, excludeTaskId)) {
            String label = "machine_code".equals(column) ? "农机" : "驾驶员";
            throw BusinessException.conflict(label + " " + value + " 在指定时间窗内已有其他任务，时间窗不得重叠");
        }
    }

    private LocalDateTime parseDateTime(String s) {
        if (s == null || s.isBlank()) {
            throw BusinessException.invalidParam("时间参数不能为空");
        }
        try {
            return LocalDateTime.parse(s, DT_FMT);
        } catch (Exception e) {
            throw BusinessException.invalidParam("时间格式错误，应为 yyyy-MM-dd HH:mm:ss");
        }
    }

    private String formatDateTime(LocalDateTime dt) {
        return dt.format(DT_FMT);
    }
}
