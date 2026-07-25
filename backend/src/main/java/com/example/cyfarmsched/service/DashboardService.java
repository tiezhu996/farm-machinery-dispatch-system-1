package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.DispatchBoard;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class DashboardService {
    private final CatalogRepository catalog;
    private final TaskRepository tasks;

    public DashboardService(CatalogRepository catalog, TaskRepository tasks) {
        this.catalog = catalog;
        this.tasks = tasks;
    }

    public Map<String, Object> overview() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", catalog.items());
        data.put("machines", catalog.machines());
        data.put("tasks", tasks.findAll());
        data.put("tracks", catalog.tracks());
        data.put("records", catalog.records());
        data.put("maintenance", catalog.reminders());
        data.put("drivers", catalog.drivers());
        data.put("board", board());
        data.put("stats", catalog.stats());
        return data;
    }

    public DispatchBoard board() {
        int pending = tasks.countByStatus(AppConstants.TASK_PENDING);
        int activeToday = tasks.countActiveToday();
        int idleMachines = catalog.countIdleMachines();
        return new DispatchBoard(
                pending + activeToday,
                idleMachines,
                catalog.workingMachines(),
                catalog.dueMaintenance(),
                catalog.sevenDayAreas(),
                catalog.sevenDayLabels());
    }

    public Map<String, Object> exportReport() {
        int rows = catalog.records().size();
        return Map.of("fileName", "farm-work-report.csv", "rows", rows, "status", "ready");
    }
}
