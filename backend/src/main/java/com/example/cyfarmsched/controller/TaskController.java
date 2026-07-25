package com.example.cyfarmsched.controller;

import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.TaskDispatchHistory;
import com.example.cyfarmsched.model.dto.*;
import com.example.cyfarmsched.service.BatchReorderService;
import com.example.cyfarmsched.service.TaskService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService service;
    private final BatchReorderService batchReorder;

    public TaskController(TaskService service, BatchReorderService batchReorder) {
        this.service = service;
        this.batchReorder = batchReorder;
    }

    @GetMapping
    public List<FarmTask> list() {
        return service.list();
    }

    @PostMapping
    public FarmTask create(@RequestBody TaskCreateRequest request) {
        return service.create(request);
    }

    @GetMapping("/{id}")
    public FarmTask get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public FarmTask update(@PathVariable Long id, @RequestBody TaskUpdateRequest request) {
        return service.update(id, request);
    }

    @GetMapping("/{id}/history")
    public List<TaskDispatchHistory> history(@PathVariable Long id) {
        return service.history(id);
    }

    @GetMapping("/{id}/recommend")
    public RecommendResult recommendForTask(@PathVariable Long id) {
        return service.recommend(id);
    }

    @PostMapping("/recommend")
    public RecommendResult recommend(@RequestBody RecommendRequest request) {
        return service.recommendForWindow(request);
    }

    @PostMapping("/{id}/dispatch")
    public FarmTask dispatch(@PathVariable Long id, @RequestBody DispatchRequest request) {
        return service.dispatch(id, request);
    }

    @PostMapping("/{id}/reassign")
    public FarmTask reassign(@PathVariable Long id, @RequestBody ReassignRequest request) {
        return service.reassign(id, request);
    }

    @PostMapping("/{id}/cancel")
    public FarmTask cancel(@PathVariable Long id, @RequestBody(required = false) CancelRequest request) {
        return service.cancel(id, request);
    }

    @PostMapping("/{id}/start")
    public FarmTask start(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        String key = body == null ? null : body.get("idempotencyKey");
        return service.start(id, key);
    }

    @PostMapping("/{id}/complete")
    public FarmTask complete(@PathVariable Long id, @RequestBody CompleteRequest request) {
        return service.complete(id, request);
    }

    // --- Batch reorder (machine breakdown / driver leave) ---

    @PostMapping("/batch-reorder/preview")
    public BatchReorderPreview previewBatchReorder(@RequestBody BatchReorderRequest request) {
        return batchReorder.preview(request);
    }

    @PostMapping("/batch-reorder/confirm")
    public Map<String, Object> confirmBatchReorder(@RequestBody BatchReorderRequest request) {
        int count = batchReorder.confirm(request);
        return Map.of("reassignedCount", count);
    }
}
