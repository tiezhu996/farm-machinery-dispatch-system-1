package com.example.cyfarmsched.service;

import com.example.cyfarmsched.repository.DashboardRepository;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class DashboardService {
    private final DashboardRepository repo;
    private final DispatchService dispatchService;

    public DashboardService(DashboardRepository repo, DispatchService dispatchService) {
        this.repo = repo;
        this.dispatchService = dispatchService;
    }

    public Map<String, Object> overview() {
        return dispatchService.overview();
    }

    public Map<String, Object> exportReport() {
        return Map.of("fileName", "farm-work-report.csv", "rows", repo.records().size(), "status", "ready");
    }
}
