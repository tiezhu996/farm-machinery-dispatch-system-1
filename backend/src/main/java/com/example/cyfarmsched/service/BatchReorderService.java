package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.Driver;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import com.example.cyfarmsched.model.TaskDispatchHistory;
import com.example.cyfarmsched.model.TaskStatus;
import com.example.cyfarmsched.model.dto.*;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class BatchReorderService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TaskRepository tasks;
    private final CatalogRepository catalog;
    private final TaskStateMachine stateMachine;
    private final ResourceOccupancyService occupancy;

    public BatchReorderService(TaskRepository tasks, CatalogRepository catalog,
                               TaskStateMachine stateMachine, ResourceOccupancyService occupancy) {
        this.tasks = tasks;
        this.catalog = catalog;
        this.stateMachine = stateMachine;
        this.occupancy = occupancy;
    }

    private static Long driverId(Driver d) {
        return d == null || d.id() == null ? null : Long.parseLong(d.id());
    }

    @Transactional(readOnly = true)
    public BatchReorderPreview preview(BatchReorderRequest req) {
        validateRequest(req);
        List<FarmTask> affected = findAffectedTasks(req);
        List<Machine> allMachines = catalog.machines();
        List<Driver> allDrivers = catalog.drivers();

        List<AffectedTaskItem> items = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();
        record PlanEntry(Long taskId, String machine, Long driver, LocalDateTime s, LocalDateTime e) {}
        List<PlanEntry> plan = new ArrayList<>();

        for (FarmTask t : affected) {
            Machine suggM = null;
            Driver suggD = null;
            for (Machine m : allMachines) {
                if (AppConstants.MACHINE_REPAIR.equals(m.status())) continue;
                if (req.isMachine() && m.code().equals(req.resourceCode())) continue;
                if (!tasks.findMachineConflicts(m.code(), t.plannedStartAt(), t.plannedEndAt(), t.id()).isEmpty()) continue;
                if (plan.stream().anyMatch(p -> p.machine().equals(m.code())
                        && windowsOverlap(p.s(), p.e(), t.plannedStartAt(), t.plannedEndAt()))) continue;
                for (Driver d : allDrivers) {
                    Long did = driverId(d);
                    if (did == null) continue;
                    if (AppConstants.DRIVER_REST.equals(d.status())) continue;
                    if (req.isDriver() && did.equals(req.driverId())) continue;
                    if (ResourceOccupancyService.isRestDay(d.restDay(), t.plannedStartAt(), t.plannedEndAt())) continue;
                    if (!tasks.findDriverConflicts(did, t.plannedStartAt(), t.plannedEndAt(), t.id()).isEmpty()) continue;
                    if (plan.stream().anyMatch(p -> p.driver().equals(did)
                            && windowsOverlap(p.s(), p.e(), t.plannedStartAt(), t.plannedEndAt()))) continue;
                    suggM = m; suggD = d; break;
                }
                if (suggM != null) break;
            }
            boolean resolvable = suggM != null && suggD != null;
            if (!resolvable) conflicts.add(t.taskNo() + " (" + t.type() + "·" + t.field() + ")");
            else plan.add(new PlanEntry(t.id(), suggM.code(), driverId(suggD), t.plannedStartAt(), t.plannedEndAt()));

            items.add(new AffectedTaskItem(t.id(), t.taskNo(), t.type(), t.field(), t.status(),
                    t.plannedStartAt().format(FMT), t.plannedEndAt().format(FMT),
                    t.assignedMachineCode(), t.assignedDriverId(), t.assignedDriverName(),
                    suggM != null ? suggM.code() : null,
                    suggD != null ? driverId(suggD) : null,
                    suggD != null ? suggD.name() : null,
                    resolvable, resolvable ? null : "无可用替代资源"));
        }

        List<AvailableMachine> machineAlts = allMachines.stream()
                .filter(m -> !AppConstants.MACHINE_REPAIR.equals(m.status()))
                .filter(m -> !(req.isMachine() && m.code().equals(req.resourceCode())))
                .map(m -> new AvailableMachine(m.code(), m.name(), m.model(), m.horsepower(), m.workHours(), m.status(), "可用", 0))
                .toList();
        List<AvailableDriver> driverAlts = allDrivers.stream()
                .filter(d -> !AppConstants.DRIVER_REST.equals(d.status()))
                .filter(d -> !(req.isDriver() && driverId(d) != null && driverId(d).equals(req.driverId())))
                .map(d -> new AvailableDriver(driverId(d), d.name(), d.phone(), d.shift(), d.restDay(), d.rating(), d.monthAreaMu(), d.status(), "可用", 0))
                .toList();

        return new BatchReorderPreview(req.resourceType(),
                req.isMachine() ? req.resourceCode() : "驾驶员#" + req.driverId(),
                affected.size(), items, conflicts, conflicts.isEmpty(), machineAlts, driverAlts);
    }

    @Transactional
    public int confirm(BatchReorderRequest req) {
        validateRequest(req);
        String idem = req.idempotencyKey();
        if (idem != null && !idem.isBlank()) {
            Optional<TaskDispatchHistory> prior = tasks.findHistoryByIdempotencyKey(0L, "BATCH_REORDER", idem);
            if (prior.isPresent()) {
                String cnt = prior.get().toStatus();
                return cnt == null || cnt.isBlank() ? 0 : Integer.parseInt(cnt);
            }
        }
        List<FarmTask> affected = findAffectedTasks(req);
        if (affected.isEmpty()) return 0;
        for (FarmTask t : affected) tasks.lockById(t.id());
        if (req.isMachine()) catalog.lockMachine(req.resourceCode());
        else catalog.lockDriver(req.driverId());

        List<Reassignment> plan = new ArrayList<>();
        if (req.isMachine()) { /* machine excluded via conflict check below */ }

        for (FarmTask t : affected) {
            FarmTask current = tasks.findById(t.id()).orElse(t);
            if (current.statusEnum() == TaskStatus.CANCELLED || current.statusEnum() == TaskStatus.COMPLETED) continue;
            if (!isTaskOnResource(current, req)) continue;

            Machine suggM = null; Driver suggD = null;
            for (Machine m : catalog.machines()) {
                if (AppConstants.MACHINE_REPAIR.equals(m.status())) continue;
                if (req.isMachine() && m.code().equals(req.resourceCode())) continue;
                // Check conflict against DB (existing tasks) and already-planned reassignments
                if (!tasks.findMachineConflicts(m.code(), current.plannedStartAt(), current.plannedEndAt(), current.id()).isEmpty()) continue;
                if (planConflictsWithMachine(plan, m.code(), current)) continue;
                for (Driver d : catalog.drivers()) {
                    Long did = driverId(d);
                    if (did == null) continue;
                    if (AppConstants.DRIVER_REST.equals(d.status())) continue;
                    if (req.isDriver() && did.equals(req.driverId())) continue;
                    if (ResourceOccupancyService.isRestDay(d.restDay(), current.plannedStartAt(), current.plannedEndAt())) continue;
                    if (!tasks.findDriverConflicts(did, current.plannedStartAt(), current.plannedEndAt(), current.id()).isEmpty()) continue;
                    if (planConflictsWithDriver(plan, did, current)) continue;
                    suggM = m; suggD = d; break;
                }
                if (suggM != null) break;
            }
            if (suggM == null || suggD == null)
                throw new BusinessException("BATCH_REORDER_PARTIAL_FAILURE",
                        "任务 " + current.taskNo() + " 无法找到替代资源，整批改派已回滚");
            plan.add(new Reassignment(current, suggM.code(), driverId(suggD), suggD.name()));
        }

        int count = 0;
        for (Reassignment r : plan) {
            FarmTask t = r.task;
            String oldM = t.assignedMachineCode(); Long oldD = t.assignedDriverId();
            TaskStatus from = t.statusEnum();
            LocalDateTime actualStart = from == TaskStatus.WORKING
                    ? (t.actualStartAt() == null ? LocalDateTime.now() : t.actualStartAt()) : null;
            int rows = tasks.assignAndTransition(t.id(), from, from, r.newMachineCode, r.newDriverId, actualStart, null, null, t.version());
            if (rows == 0) throw new BusinessException("VERSION_CONFLICT", "任务 " + t.taskNo() + " 被并发修改");
            insertHistory(t.id(), "REASSIGN", from.label(), from.label(), r.newMachineCode, r.newDriverId, req.reason());
            occupancy.recomputeAfterChange(oldM, oldD, r.newMachineCode, r.newDriverId, t.id());
            count++;
        }
        if (req.isMachine()) catalog.recomputeMachineStatus(req.resourceCode(), null);
        else catalog.recomputeDriverStatus(req.driverId(), null);

        if (idem != null && !idem.isBlank()) {
            try { insertHistory(0L, "BATCH_REORDER", null, String.valueOf(count), null, null, req.reason(), idem); }
            catch (DuplicateKeyException ignored) {}
        }
        return count;
    }

    private boolean planConflictsWithMachine(List<Reassignment> plan, String code, FarmTask candidate) {
        for (Reassignment r : plan) {
            if (!r.newMachineCode.equals(code)) continue;
            if (windowsOverlap(r.task.plannedStartAt(), r.task.plannedEndAt(),
                    candidate.plannedStartAt(), candidate.plannedEndAt())) return true;
        }
        return false;
    }

    private boolean planConflictsWithDriver(List<Reassignment> plan, Long did, FarmTask candidate) {
        for (Reassignment r : plan) {
            if (!r.newDriverId.equals(did)) continue;
            if (windowsOverlap(r.task.plannedStartAt(), r.task.plannedEndAt(),
                    candidate.plannedStartAt(), candidate.plannedEndAt())) return true;
        }
        return false;
    }

    private boolean windowsOverlap(LocalDateTime a1, LocalDateTime a2, LocalDateTime b1, LocalDateTime b2) {
        return a1.isBefore(b2) && b1.isBefore(a2);
    }

    private void validateRequest(BatchReorderRequest req) {
        if (req == null) throw new BusinessException("INVALID_ARGUMENT", "请求体不能为空");
        if (!req.isMachine() && !req.isDriver()) throw new BusinessException("INVALID_ARGUMENT", "resourceType 必须为 MACHINE 或 DRIVER");
        if (req.isMachine() && (req.resourceCode() == null || req.resourceCode().isBlank())) throw new BusinessException("INVALID_ARGUMENT", "农机编号不能为空");
        if (req.isDriver() && req.driverId() == null) throw new BusinessException("INVALID_ARGUMENT", "驾驶员ID不能为空");
    }

    private List<FarmTask> findAffectedTasks(BatchReorderRequest req) {
        return req.isMachine() ? tasks.findActiveTasksByMachine(req.resourceCode()) : tasks.findActiveTasksByDriver(req.driverId());
    }

    private boolean isTaskOnResource(FarmTask t, BatchReorderRequest req) {
        return req.isMachine() ? req.resourceCode().equals(t.assignedMachineCode()) : req.driverId().equals(t.assignedDriverId());
    }

    private void insertHistory(Long taskId, String action, String from, String to, String machine, Long driverId, String reason, String idem) {
        Driver d = driverId == null ? null : catalog.driverById(driverId);
        tasks.insertHistory(new TaskDispatchHistory(null, taskId, action, from, to, machine, driverId, d == null ? null : d.name(), reason, idem, "系统", LocalDateTime.now()));
    }
    private void insertHistory(Long taskId, String action, String from, String to, String machine, Long driverId, String reason) {
        insertHistory(taskId, action, from, to, machine, driverId, reason, null);
    }

    private record Reassignment(FarmTask task, String newMachineCode, Long newDriverId, String newDriverName) {}
}
