package com.example.cyfarmsched.service;

import com.example.cyfarmsched.model.DashboardItem;
import com.example.cyfarmsched.repository.BoardQueryRepository;
import com.example.cyfarmsched.repository.DriverRepository;
import com.example.cyfarmsched.repository.MachineRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class DashboardService {
    private final TaskRepository taskRepo;
    private final MachineRepository machineRepo;
    private final DriverRepository driverRepo;
    private final BoardQueryRepository boardRepo;

    public DashboardService(TaskRepository taskRepo, MachineRepository machineRepo,
                            DriverRepository driverRepo, BoardQueryRepository boardRepo) {
        this.taskRepo = taskRepo;
        this.machineRepo = machineRepo;
        this.driverRepo = driverRepo;
        this.boardRepo = boardRepo;
    }

    public Map<String, Object> overview() {
        return Map.of(
                "items", dashboardItems(),
                "machines", machineRepo.findAll(),
                "tasks", taskRepo.findAll(),
                "tracks", boardRepo.findTracks(),
                "records", boardRepo.findRecords(),
                "maintenance", boardRepo.findReminders(),
                "drivers", driverRepo.findAll(),
                "board", boardRepo.computeBoard(),
                "stats", boardRepo.computeStats());
    }

    public Map<String, Object> exportReport() {
        return Map.of("fileName", "farm-work-report.csv", "rows", boardRepo.findRecords().size(), "status", "ready");
    }

    private List<DashboardItem> dashboardItems() {
        return List.of(
                new DashboardItem("module-1", "农机档案", "唯一编号、二维码、照片和状态筛选", "运行中", 92),
                new DashboardItem("module-2", "任务调度", "推荐空闲农机和驾驶员并支持派单", "运行中", 90),
                new DashboardItem("module-3", "轨迹地图", "实时位置、历史轨迹和地块边界", "运行中", 88),
                new DashboardItem("module-4", "作业统计", "日报、月报、油耗成本和面积统计", "运行中", 91),
                new DashboardItem("module-5", "保养提醒", "按工时和日历周期生成预警", "运行中", 87),
                new DashboardItem("module-6", "驾驶员", "证照、排班、评价和历史作业量", "运行中", 89),
                new DashboardItem("module-7", "调度看板", "待办、空闲、作业中和七日趋势", "运行中", 93));
    }
}
