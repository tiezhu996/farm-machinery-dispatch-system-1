package com.example.cyfarmsched.controller;

import com.example.cyfarmsched.model.*;
import com.example.cyfarmsched.service.TaskService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {
    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    public List<FarmTask> listTasks() {
        return taskService.listTasks();
    }

    @GetMapping("/{taskId}")
    public FarmTask getTask(@PathVariable Long taskId) {
        return taskService.getTask(taskId);
    }

    @PostMapping
    public FarmTask createTask(@RequestBody TaskRequest req) {
        return taskService.createTask(req);
    }

    @PutMapping("/{taskId}")
    public FarmTask updateTask(@PathVariable Long taskId, @RequestBody TaskRequest req) {
        return taskService.updateTask(taskId, req);
    }

    @DeleteMapping("/{taskId}")
    public Map<String, Object> deleteTask(@PathVariable Long taskId) {
        taskService.deleteTask(taskId);
        return Map.of("taskId", taskId, "message", "删除成功");
    }

    @GetMapping("/{taskId}/recommend")
    public ResourceAvailability recommend(
            @PathVariable Long taskId,
            @RequestParam String start,
            @RequestParam String end) {
        return taskService.recommendResources(taskId, start, end);
    }

    @PostMapping("/{taskId}/dispatch")
    public Map<String, Object> dispatch(@PathVariable Long taskId, @RequestBody DispatchRequest req) {
        return taskService.confirmDispatch(taskId, req);
    }

    @PostMapping("/{taskId}/reassign")
    public Map<String, Object> reassign(@PathVariable Long taskId, @RequestBody DispatchRequest req) {
        return taskService.reassignTask(taskId, req);
    }

    @PostMapping("/{taskId}/start")
    public Map<String, Object> start(@PathVariable Long taskId, @RequestBody(required = false) ActionRequest req) {
        return taskService.startTask(taskId, req);
    }

    @PostMapping("/{taskId}/complete")
    public Map<String, Object> complete(@PathVariable Long taskId, @RequestBody(required = false) ActionRequest req) {
        return taskService.completeTask(taskId, req);
    }

    @PostMapping("/{taskId}/cancel")
    public Map<String, Object> cancel(@PathVariable Long taskId, @RequestBody(required = false) ActionRequest req) {
        return taskService.cancelTask(taskId, req);
    }

    @GetMapping("/{taskId}/history")
    public List<DispatchHistory> history(@PathVariable Long taskId) {
        return taskService.getTaskHistory(taskId);
    }

    @GetMapping("/batch-reschedule/preview")
    public Map<String, Object> previewBatchReschedule(
            @RequestParam(required = false) String machine,
            @RequestParam(required = false) String driver) {
        return taskService.previewBatchReschedule(machine, driver);
    }

    @PostMapping("/batch-reschedule/execute")
    @SuppressWarnings("unchecked")
    public Map<String, Object> executeBatchReschedule(@RequestBody Map<String, Object> body) {
        String machine = (String) body.get("machine");
        String driver = (String) body.get("driver");
        List<Map<String, Object>> assignments = (List<Map<String, Object>>) body.get("assignments");
        String idemKey = (String) body.get("idempotencyKey");
        return taskService.executeBatchReschedule(machine, driver, assignments, idemKey);
    }
}
