package com.example.cyfarmsched.controller;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.model.DispatchLog;
import com.example.cyfarmsched.model.DispatchPlan;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Recommendation;
import com.example.cyfarmsched.service.DashboardService;
import com.example.cyfarmsched.service.DispatchService;
import com.example.cyfarmsched.service.PlanService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class DashboardController {
    private final DashboardService service;
    private final DispatchService dispatch;
    private final PlanService plans;

    public DashboardController(DashboardService service, DispatchService dispatch, PlanService plans) {
        this.service = service;
        this.dispatch = dispatch;
        this.plans = plans;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", AppConstants.SERVICE_NAME);
    }

    @GetMapping("/dashboard/overview")
    public Map<String, Object> overview() {
        return service.overview();
    }

    @GetMapping("/reports/work/export")
    public Map<String, Object> exportReport() {
        return service.exportReport();
    }

    // ---------------- 任务与调度闭环 ----------------
    @PostMapping("/tasks")
    public FarmTask createTask(@RequestBody Map<String, Object> body) {
        return dispatch.createTask(body);
    }

    @PutMapping("/tasks/{taskId}")
    public FarmTask updateTask(@PathVariable long taskId, @RequestBody Map<String, Object> body) {
        return dispatch.updateTask(taskId, body);
    }

    @GetMapping("/tasks/{taskId}/recommendation")
    public Recommendation recommend(@PathVariable long taskId) {
        return dispatch.recommend(taskId);
    }

    @PostMapping("/tasks/{taskId}/dispatch")
    public FarmTask dispatchTask(@PathVariable long taskId, @RequestBody Map<String, Object> body) {
        return dispatch.dispatch(taskId, body);
    }

    @PostMapping("/tasks/{taskId}/start")
    public FarmTask start(@PathVariable long taskId, @RequestBody(required = false) Map<String, Object> body) {
        return dispatch.start(taskId, body == null ? Map.of() : body);
    }

    @PostMapping("/tasks/{taskId}/complete")
    public FarmTask complete(@PathVariable long taskId, @RequestBody(required = false) Map<String, Object> body) {
        return dispatch.complete(taskId, body == null ? Map.of() : body);
    }

    @PostMapping("/tasks/{taskId}/cancel")
    public FarmTask cancel(@PathVariable long taskId, @RequestBody(required = false) Map<String, Object> body) {
        return dispatch.cancel(taskId, body == null ? Map.of() : body);
    }

    @GetMapping("/dispatch/history")
    public List<DispatchLog> history(@RequestParam(required = false) Long taskId) {
        return dispatch.history(taskId);
    }

    // ---------------- 批量调度方案 ----------------
    @PostMapping("/plans")
    public DispatchPlan createPlan(@RequestBody Map<String, Object> body) {
        return plans.createDraft(body);
    }

    @GetMapping("/plans")
    public List<DispatchPlan> listPlans() {
        return plans.allPlans();
    }

    @GetMapping("/plans/{planId}")
    public DispatchPlan getPlan(@PathVariable long planId) {
        return plans.getPlan(planId);
    }

    @PostMapping("/plans/{planId}/preview")
    public DispatchPlan preview(@PathVariable long planId) {
        return plans.preview(planId);
    }

    @PutMapping("/plans/{planId}/items/{taskId}")
    public DispatchPlan adjustItem(@PathVariable long planId, @PathVariable long taskId,
                                   @RequestBody Map<String, Object> body) {
        return plans.adjustItem(planId, taskId, body);
    }

    @PostMapping("/plans/{planId}/commit")
    public DispatchPlan commitPlan(@PathVariable long planId, @RequestBody(required = false) Map<String, Object> body) {
        return plans.commit(planId, body == null ? Map.of() : body);
    }

    @PostMapping("/plans/{planId}/cancel")
    public DispatchPlan cancelPlan(@PathVariable long planId, @RequestBody(required = false) Map<String, Object> body) {
        return plans.cancel(planId, body == null ? Map.of() : body);
    }
}
