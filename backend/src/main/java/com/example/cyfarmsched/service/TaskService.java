package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.Driver;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.TaskDispatchHistory;
import com.example.cyfarmsched.model.TaskStatus;
import com.example.cyfarmsched.model.dto.*;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class TaskService {

    private final TaskRepository tasks;
    private final CatalogRepository catalog;
    private final TaskStateMachine stateMachine;
    private final ResourceOccupancyService occupancy;
    private final TaskRecommendationService recommendation;

    public TaskService(TaskRepository tasks, CatalogRepository catalog, TaskStateMachine stateMachine,
                       ResourceOccupancyService occupancy, TaskRecommendationService recommendation) {
        this.tasks = tasks;
        this.catalog = catalog;
        this.stateMachine = stateMachine;
        this.occupancy = occupancy;
        this.recommendation = recommendation;
    }

    @Transactional(readOnly = true)
    public List<FarmTask> list() {
        return tasks.findAll();
    }

    @Transactional(readOnly = true)
    public FarmTask get(Long id) {
        return tasks.findById(id).orElseThrow(() -> new BusinessException("TASK_NOT_FOUND", "任务不存在: " + id));
    }

    @Transactional
    public FarmTask create(TaskCreateRequest req) {
        validateCreate(req);
        String key = blankToNull(req.idempotencyKey());
        if (key != null) {
            Optional<FarmTask> existing = tasks.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        String taskNo = "T" + System.currentTimeMillis();
        FarmTask draft = new FarmTask(
                null, taskNo, req.taskType(), req.fieldName(), req.areaMu(), req.estimatedHours(),
                AppConstants.TASK_PENDING, defaultPriority(req.priority()),
                req.plannedStartAt(), req.plannedEndAt(),
                null, null, null,
                null, null, null, null,
                req.notes(), key, 0, null, null);
        try {
            FarmTask saved = tasks.insert(draft);
            insertHistory(saved.id(), AppConstants.HISTORY_CREATE, null, AppConstants.TASK_PENDING,
                    null, null, req.notes(), key);
            return saved;
        } catch (DuplicateKeyException e) {
            if (key != null) {
                return tasks.findByIdempotencyKey(key).orElseThrow(
                        () -> new BusinessException("CONCURRENT_MODIFICATION", "并发创建冲突，请重试"));
            }
            throw new BusinessException("CONCURRENT_MODIFICATION", "并发创建冲突，请重试");
        }
    }

    @Transactional
    public FarmTask update(Long id, TaskUpdateRequest req) {
        FarmTask existing = tasks.lockById(id);
        if (existing == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + id);
        }
        if (!Objects.equals(existing.status(), AppConstants.TASK_PENDING)) {
            throw new BusinessException("INVALID_STATE", "只有待派单任务可编辑");
        }
        validateWindow(req.plannedStartAt(), req.plannedEndAt());
        if (req.areaMu() == null || req.areaMu() <= 0) {
            throw new BusinessException("INVALID_AREA", "面积必须大于 0 亩");
        }
        if (req.estimatedHours() == null || req.estimatedHours() <= 0) {
            throw new BusinessException("INVALID_HOURS", "工时必须大于 0 小时");
        }
        FarmTask updated = new FarmTask(existing.id(), existing.taskNo(),
                req.taskType(), req.fieldName(), req.areaMu(), req.estimatedHours(),
                existing.status(), defaultPriority(req.priority()),
                req.plannedStartAt(), req.plannedEndAt(),
                existing.assignedMachineCode(), existing.assignedDriverId(), existing.assignedDriverName(),
                existing.actualStartAt(), existing.actualEndAt(), existing.actualHours(), existing.actualAreaMu(),
                req.notes(), existing.idempotencyKey(),
                req.version() == null ? existing.version() : req.version().intValue(),
                existing.createdAt(), existing.updatedAt());
        return withIdempotent(req.idempotencyKey(), existing, AppConstants.HISTORY_EDIT,
                AppConstants.TASK_PENDING, AppConstants.TASK_PENDING,
                null, null, "编辑任务",
                () -> {
                    int rows = tasks.updateEditableFields(updated);
                    if (rows == 0) {
                        throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
                    }
                    return get(id);
                });
    }

    @Transactional(readOnly = true)
    public RecommendResult recommend(Long taskId) {
        return recommendation.recommendForTask(taskId);
    }

    @Transactional(readOnly = true)
    public RecommendResult recommendForWindow(RecommendRequest req) {
        return recommendation.recommendForWindow(req);
    }

    @Transactional
    public FarmTask dispatch(Long taskId, DispatchRequest req) {
        if (req == null || req.machineCode() == null || req.driverId() == null) {
            throw new BusinessException("INVALID_ARGUMENT", "派单需指定农机和驾驶员");
        }
        FarmTask task = tasks.lockById(taskId);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + taskId);
        }
        return withIdempotent(req.idempotencyKey(), task, AppConstants.HISTORY_DISPATCH,
                task.status(), AppConstants.TASK_DISPATCHED,
                req.machineCode(), req.driverId(), "派单",
                () -> doAssign(task, TaskStatus.PENDING, TaskStatus.DISPATCHED,
                        req.machineCode(), req.driverId(), null, null, null));
    }

    @Transactional
    public FarmTask reassign(Long taskId, ReassignRequest req) {
        if (req == null || req.machineCode() == null || req.driverId() == null) {
            throw new BusinessException("INVALID_ARGUMENT", "改派需指定新的农机和驾驶员");
        }
        FarmTask task = tasks.lockById(taskId);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + taskId);
        }
        TaskStatus from = task.statusEnum();
        if (from != TaskStatus.DISPATCHED && from != TaskStatus.WORKING) {
            throw new BusinessException("INVALID_STATE", "只有已派单/作业中任务可改派");
        }
        LocalDateTime actualStartAt = from == TaskStatus.WORKING
                ? (task.actualStartAt() == null ? LocalDateTime.now() : task.actualStartAt())
                : null;
        String oldMachine = task.assignedMachineCode();
        Long oldDriver = task.assignedDriverId();
        return withIdempotent(req.idempotencyKey(), task, AppConstants.HISTORY_REASSIGN,
                from.label(), from.label(),
                req.machineCode(), req.driverId(),
                req.reason() == null ? "改派" : req.reason(),
                () -> {
                    // Lock and validate new resources (serialises concurrent dispatches)
                    occupancy.lockAndValidate(req.machineCode(), req.driverId(),
                            task.plannedStartAt(), task.plannedEndAt(), task.id());
                    int rows = tasks.assignAndTransition(task.id(), from, from,
                            req.machineCode(), req.driverId(), actualStartAt, null, null, task.version());
                    if (rows == 0) {
                        throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
                    }
                    occupancy.recomputeAfterChange(oldMachine, oldDriver, req.machineCode(), req.driverId(), task.id());
                    return get(task.id());
                });
    }

    @Transactional
    public FarmTask cancel(Long taskId, CancelRequest req) {
        FarmTask task = tasks.lockById(taskId);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + taskId);
        }
        return withIdempotent(req == null ? null : req.idempotencyKey(), task,
                AppConstants.HISTORY_CANCEL, task.status(), AppConstants.TASK_CANCELLED,
                null, null, req == null ? "取消" : req.reason(),
                () -> {
                    stateMachine.assertTransition(task.statusEnum(), TaskStatus.CANCELLED);
                    String oldMachine = task.assignedMachineCode();
                    Long oldDriver = task.assignedDriverId();
                    int rows = tasks.clearAssignmentAndTransition(task.id(), task.statusEnum(),
                            TaskStatus.CANCELLED, task.version());
                    if (rows == 0) {
                        throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
                    }
                    occupancy.recomputeAfterChange(oldMachine, oldDriver, null, null, task.id());
                    return get(taskId);
                });
    }

    @Transactional
    public FarmTask start(Long taskId, String idempotencyKey) {
        FarmTask task = tasks.lockById(taskId);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + taskId);
        }
        return withIdempotent(idempotencyKey, task, AppConstants.HISTORY_START,
                AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING,
                task.assignedMachineCode(), task.assignedDriverId(), "开始作业",
                () -> {
                    if (!AppConstants.TASK_DISPATCHED.equals(task.status())) {
                        throw new BusinessException("INVALID_STATE", "只有已派单任务可开始作业");
                    }
                    stateMachine.assertTransition(TaskStatus.DISPATCHED, TaskStatus.WORKING);
                    int rows = tasks.assignAndTransition(task.id(), TaskStatus.DISPATCHED, TaskStatus.WORKING,
                            null, null, LocalDateTime.now(), null, null, task.version());
                    if (rows == 0) {
                        throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
                    }
                    // Recompute: DISPATCHED→WORKING moves resource from 已派单 to 作业中
                    occupancy.recomputeAfterChange(task.assignedMachineCode(), task.assignedDriverId(),
                            task.assignedMachineCode(), task.assignedDriverId(), null);
                    return get(taskId);
                });
    }

    @Transactional
    public FarmTask complete(Long taskId, CompleteRequest req) {
        if (req == null || req.actualHours() == null || req.actualHours() <= 0) {
            throw new BusinessException("INVALID_HOURS", "完工需要上报实际工时（小时）");
        }
        if (req.actualAreaMu() == null || req.actualAreaMu() <= 0) {
            throw new BusinessException("INVALID_AREA", "完工需要上报实际作业面积（亩）");
        }
        FarmTask task = tasks.lockById(taskId);
        if (task == null) {
            throw new BusinessException("TASK_NOT_FOUND", "任务不存在: " + taskId);
        }
        return withIdempotent(req.idempotencyKey(), task, AppConstants.HISTORY_COMPLETE,
                AppConstants.TASK_WORKING, AppConstants.TASK_COMPLETED,
                task.assignedMachineCode(), task.assignedDriverId(), "完成作业",
                () -> {
                    if (!AppConstants.TASK_WORKING.equals(task.status())) {
                        throw new BusinessException("INVALID_STATE", "只有作业中任务可完工");
                    }
                    stateMachine.assertTransition(TaskStatus.WORKING, TaskStatus.COMPLETED);
                    String machine = task.assignedMachineCode();
                    Long driverId = task.assignedDriverId();
                    int rows = tasks.assignAndTransition(task.id(), TaskStatus.WORKING, TaskStatus.COMPLETED,
                            null, null, null, req.actualHours(), req.actualAreaMu(), task.version());
                    if (rows == 0) {
                        throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
                    }
                    if (machine != null) {
                        catalog.incrementMachineWorkHours(machine, req.actualHours());
                    }
                    occupancy.recomputeAfterChange(machine, driverId, null, null, task.id());
                    Driver d = driverId == null ? null : catalog.driverById(driverId);
                    catalog.insertWorkRecord(machine,
                            d == null ? (task.assignedDriverName() == null ? "" : task.assignedDriverName()) : d.name(),
                            task.type(), req.actualHours(), req.actualAreaMu());
                    return get(taskId);
                });
    }

    @Transactional(readOnly = true)
    public List<TaskDispatchHistory> history(Long taskId) {
        get(taskId);
        return tasks.findHistoryByTaskId(taskId);
    }

    private FarmTask doAssign(FarmTask task, TaskStatus expectedFrom, TaskStatus to,
                              String machineCode, Long driverId,
                              LocalDateTime actualStartAt, Double actualHours, Double actualAreaMu) {
        stateMachine.assertTransition(expectedFrom, to);
        // Lock rows + validate conflicts within the transaction
        occupancy.lockAndValidate(machineCode, driverId, task.plannedStartAt(), task.plannedEndAt(), task.id());
        int rows = tasks.assignAndTransition(task.id(), expectedFrom, to,
                machineCode, driverId, actualStartAt, actualHours, actualAreaMu, task.version());
        if (rows == 0) {
            throw new BusinessException("VERSION_CONFLICT", "任务已被他人修改，请刷新后重试");
        }
        occupancy.recomputeAfterChange(null, null, machineCode, driverId, null);
        return get(task.id());
    }

    /**
     * Wraps a mutating action with (task, action, key)-scoped idempotency.
     * On DuplicateKeyException (concurrent insert of same history key), re-checks
     * whether the idempotency record now exists. If it does, this is a genuine
     * retry → return current task state. If not, a different unique constraint
     * was violated (e.g. concurrent resource conflict) → surface as conflict.
     */
    private FarmTask withIdempotent(String key, FarmTask task, String action,
                                    String fromStatus, String toStatus,
                                    String machineCode, Long driverId, String reason,
                                    java.util.function.Supplier<FarmTask> actionFn) {
        String idem = blankToNull(key);
        if (idem != null) {
            Optional<TaskDispatchHistory> prior = tasks.findHistoryByIdempotencyKey(task.id(), action, idem);
            if (prior.isPresent()) {
                return get(task.id());
            }
        }
        try {
            FarmTask result = actionFn.get();
            insertHistory(task.id(), action, fromStatus, toStatus, machineCode, driverId, reason, idem);
            return result;
        } catch (DuplicateKeyException e) {
            // A concurrent transaction may have inserted the same (task, action, key)
            // history row, OR a different unique constraint fired.
            if (idem != null) {
                Optional<TaskDispatchHistory> prior = tasks.findHistoryByIdempotencyKey(task.id(), action, idem);
                if (prior.isPresent()) {
                    return get(task.id());
                }
            }
            // Not an idempotent retry — it's a real concurrency conflict
            throw new BusinessException("CONCURRENT_MODIFICATION",
                    "并发操作冲突，同一资源可能已被其他任务占用，请刷新后重试");
        }
    }

    private void insertHistory(Long taskId, String action, String fromStatus, String toStatus,
                               String machineCode, Long driverId, String reason, String idem) {
        Driver d = driverId == null ? null : catalog.driverById(driverId);
        String driverName = d == null ? null : d.name();
        tasks.insertHistory(new TaskDispatchHistory(null, taskId, action,
                fromStatus, toStatus, machineCode, driverId, driverName,
                reason, idem, "系统", LocalDateTime.now()));
    }

    private void validateCreate(TaskCreateRequest req) {
        if (req == null) {
            throw new BusinessException("INVALID_ARGUMENT", "请求体不能为空");
        }
        if (req.taskType() == null || req.taskType().isBlank()) {
            throw new BusinessException("INVALID_ARGUMENT", "作业类型不能为空");
        }
        if (req.fieldName() == null || req.fieldName().isBlank()) {
            throw new BusinessException("INVALID_ARGUMENT", "地块不能为空");
        }
        if (req.areaMu() == null || req.areaMu() <= 0) {
            throw new BusinessException("INVALID_AREA", "面积必须大于 0 亩");
        }
        if (req.estimatedHours() == null || req.estimatedHours() <= 0) {
            throw new BusinessException("INVALID_HOURS", "工时必须大于 0 小时");
        }
        validateWindow(req.plannedStartAt(), req.plannedEndAt());
    }

    private void validateWindow(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            throw new BusinessException("INVALID_WINDOW", "时间窗必须包含开始和结束时间");
        }
        if (!end.isAfter(start)) {
            throw new BusinessException("INVALID_WINDOW", "时间窗结束时间必须晚于开始时间");
        }
    }

    private static String defaultPriority(String p) {
        if (p == null || p.isBlank()) {
            return "中";
        }
        return p;
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }
}
