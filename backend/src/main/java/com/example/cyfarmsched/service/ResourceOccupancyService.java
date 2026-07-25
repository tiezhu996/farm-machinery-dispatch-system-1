package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.Driver;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ResourceOccupancyService {

    private final TaskRepository tasks;
    private final CatalogRepository catalog;

    public ResourceOccupancyService(TaskRepository tasks, CatalogRepository catalog) {
        this.tasks = tasks;
        this.catalog = catalog;
    }

    /**
     * Locks machine and driver rows (SELECT ... FOR UPDATE) then validates
     * that they exist, are not in repair/rest, have no conflicting active
     * assignments, and the driver's rest day doesn't overlap the window.
     * Must be called within a transaction so the locks are held until commit.
     */
    public void lockAndValidate(String machineCode, Long driverId,
                                LocalDateTime start, LocalDateTime end, Long excludeTaskId) {
        if (start == null || end == null) {
            throw new BusinessException("INVALID_WINDOW", "任务时间窗不完整");
        }
        if (!end.isAfter(start)) {
            throw new BusinessException("INVALID_WINDOW", "时间窗结束时间必须晚于开始时间");
        }

        // Lock resource rows in deterministic order to prevent deadlocks:
        // machine first, then driver. This serialises concurrent dispatches
        // targeting the same resource so exactly one can succeed.
        Machine m = catalog.lockMachine(machineCode);
        if (m == null) {
            throw new BusinessException("MACHINE_NOT_FOUND", "农机不存在: " + machineCode);
        }
        if (AppConstants.MACHINE_REPAIR.equals(m.status())) {
            throw new BusinessException("MACHINE_IN_REPAIR", "农机维修中，不可派工: " + machineCode);
        }

        Driver d = catalog.lockDriver(driverId);
        if (d == null) {
            throw new BusinessException("DRIVER_NOT_FOUND", "驾驶员不存在: " + driverId);
        }
        if (AppConstants.DRIVER_REST.equals(d.status())) {
            throw new BusinessException("DRIVER_RESTING", "驾驶员休息中，不可派工: " + d.name());
        }
        if (isRestDay(d.restDay(), start, end)) {
            throw new BusinessException("DRIVER_RESTING",
                    "驾驶员 " + d.name() + " 的休息日 " + d.restDay() + " 覆盖该时间窗，不可派工");
        }

        List<FarmTask> mc = tasks.findMachineConflicts(machineCode, start, end, excludeTaskId);
        if (!mc.isEmpty()) {
            throw new BusinessException("RESOURCE_CONFLICT",
                    "农机 " + machineCode + " 在该时间窗已有派单: " + describeConflict(mc.get(0)));
        }
        List<FarmTask> dc = tasks.findDriverConflicts(driverId, start, end, excludeTaskId);
        if (!dc.isEmpty()) {
            throw new BusinessException("RESOURCE_CONFLICT",
                    "驾驶员 " + d.name() + " 在该时间窗已有派单: " + describeConflict(dc.get(0)));
        }
    }

    public void recomputeAfterChange(String oldMachineCode, Long oldDriverId,
                                     String newMachineCode, Long newDriverId,
                                     Long taskId) {
        if (oldMachineCode != null) {
            catalog.recomputeMachineStatus(oldMachineCode, taskId);
        }
        if (oldDriverId != null) {
            catalog.recomputeDriverStatus(oldDriverId, taskId);
        }
        if (newMachineCode != null) {
            catalog.recomputeMachineStatus(newMachineCode, null);
        }
        if (newDriverId != null) {
            catalog.recomputeDriverStatus(newDriverId, null);
        }
    }

    static boolean isRestDay(String restDay, LocalDateTime start, LocalDateTime end) {
        if (restDay == null || start == null) {
            return false;
        }
        LocalDateTime cursor = start.toLocalDate().atStartOfDay();
        LocalDateTime stop = end == null ? start : end;
        for (int i = 0; i < 366; i++) {
            if (restDay.contains(weekdayLabel(cursor.getDayOfWeek()))) {
                return true;
            }
            LocalDateTime next = cursor.plusDays(1);
            if (next.isAfter(stop)) {
                break;
            }
            cursor = next;
        }
        return false;
    }

    static String weekdayLabel(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    private static String describeConflict(FarmTask t) {
        return t.taskNo() + " " + t.type() + " " + t.plannedStartAt() + "~" + t.plannedEndAt();
    }
}
