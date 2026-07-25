package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.TimeWindow;
import com.example.cyfarmsched.model.dto.AvailableDriver;
import com.example.cyfarmsched.model.dto.AvailableMachine;
import com.example.cyfarmsched.model.dto.RecommendRequest;
import com.example.cyfarmsched.model.dto.RecommendResult;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class TaskRecommendationService {

    private final TaskRepository tasks;
    private final CatalogRepository catalog;

    public TaskRecommendationService(TaskRepository tasks, CatalogRepository catalog) {
        this.tasks = tasks;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public RecommendResult recommendForTask(Long taskId) {
        com.example.cyfarmsched.model.FarmTask task = tasks.findById(taskId)
                .orElseThrow(() -> new com.example.cyfarmsched.exceptions.BusinessException(
                        "TASK_NOT_FOUND", "任务不存在: " + taskId));
        return recommendForWindow(task.plannedStartAt(), task.plannedEndAt(), task.type());
    }

    @Transactional(readOnly = true)
    public RecommendResult recommendForWindow(RecommendRequest req) {
        if (req == null || req.start() == null || req.end() == null) {
            throw new com.example.cyfarmsched.exceptions.BusinessException("INVALID_WINDOW", "推荐需要提供时间窗");
        }
        if (!req.end().isAfter(req.start())) {
            throw new com.example.cyfarmsched.exceptions.BusinessException("INVALID_WINDOW", "时间窗结束时间必须晚于开始时间");
        }
        return recommendForWindow(req.start(), req.end(), req.taskType());
    }

    RecommendResult recommendForWindow(LocalDateTime start, LocalDateTime end, String taskType) {
        TimeWindow window = new TimeWindow(start, end);
        List<AvailableMachine> machines = catalog.machines().stream()
                .filter(m -> !AppConstants.MACHINE_REPAIR.equals(m.status()))
                .filter(m -> tasks.findMachineConflicts(m.code(), start, end, null).isEmpty())
                .map(m -> new AvailableMachine(m.code(), m.name(), m.model(), m.horsepower(), m.workHours(),
                        m.status(), reasonForMachine(m), scoreMachine(m)))
                .sorted(Comparator.comparingDouble(AvailableMachine::score).reversed())
                .collect(Collectors.toList());

        List<AvailableDriver> drivers = catalog.drivers().stream()
                .filter(d -> !AppConstants.DRIVER_REST.equals(d.status()))
                .filter(d -> !ResourceOccupancyService.isRestDay(d.restDay(), start, end))
                .filter(d -> tasks.findDriverConflicts(Long.valueOf(d.id()), start, end, null).isEmpty())
                .map(d -> new AvailableDriver(Long.valueOf(d.id()), d.name(), d.phone(), d.shift(), d.restDay(),
                        d.rating(), d.monthAreaMu(), d.status(),
                        reasonForDriver(d), scoreDriver(d)))
                .sorted(Comparator.comparingDouble(AvailableDriver::score).reversed())
                .collect(Collectors.toList());

        return new RecommendResult(start, end, taskType, machines, drivers);
    }

    private static String reasonForMachine(com.example.cyfarmsched.model.Machine m) {
        return AppConstants.MACHINE_IDLE.equals(m.status()) ? "时间窗空闲" : ("当前" + m.status());
    }

    private static String reasonForDriver(com.example.cyfarmsched.model.Driver d) {
        return "班次 " + d.shift() + "，评分 " + d.rating();
    }

    private static double scoreMachine(com.example.cyfarmsched.model.Machine m) {
        return 1000.0 - m.workHours();
    }

    private static double scoreDriver(com.example.cyfarmsched.model.Driver d) {
        return d.rating() * 100.0 - d.monthAreaMu();
    }
}
