package com.example.cyfarmsched.service;

import com.example.cyfarmsched.config.DatabaseMigration;
import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.ActionRequest;
import com.example.cyfarmsched.model.DispatchRequest;
import com.example.cyfarmsched.model.DispatchHistory;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.TaskRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DispatchFlowIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TaskService taskService;

    @Autowired
    private DatabaseMigration migration;

    @BeforeEach
    void setup() {
        createSchemaV2();
        insertSeedData();
        try { migration.run(null); } catch (Exception ignored) {}
    }

    @Test
    void fullDispatchLifecycleUpdatesResourceState() {
        Long taskId = createPendingTask("耕地", "东河", 120.0, 6.0);

        taskService.confirmDispatch(taskId, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-25 08:00:00", "2026-07-25 17:00:00",
                "idem-1", null));

        FarmTask dispatched = taskService.getTask(taskId);
        assertEquals(AppConstants.TASK_DISPATCHED, dispatched.status());
        assertEquals("NJ-2026-001", dispatched.machineCode());
        assertEquals("周明", dispatched.driverName());

        taskService.startTask(taskId, null);
        FarmTask inProgress = taskService.getTask(taskId);
        assertEquals(AppConstants.TASK_IN_PROGRESS, inProgress.status());

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals(AppConstants.STATUS_WORKING, machineStatus);
        String driverStatus = jdbc.queryForObject("SELECT status FROM drivers WHERE name='周明'", String.class);
        assertEquals(AppConstants.STATUS_WORKING, driverStatus);

        taskService.completeTask(taskId, null);
        FarmTask completed = taskService.getTask(taskId);
        assertEquals(AppConstants.TASK_COMPLETED, completed.status());

        machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals(AppConstants.STATUS_IDLE, machineStatus);
        driverStatus = jdbc.queryForObject("SELECT status FROM drivers WHERE name='周明'", String.class);
        assertEquals(AppConstants.STATUS_IDLE, driverStatus);

        List<DispatchHistory> history = taskService.getTaskHistory(taskId);
        assertTrue(history.size() >= 4, "should have create+dispatch+start+complete history entries, got: " + history.size());
    }

    @Test
    void cancelReleasesResources() {
        Long taskId = createPendingTask("播种", "南坡", 80.0, 4.0);

        taskService.confirmDispatch(taskId, new DispatchRequest(
                "NJ-2026-002", "何燕",
                "2026-07-25 09:00:00", "2026-07-25 13:00:00",
                "idem-cancel", null));

        taskService.cancelTask(taskId, new ActionRequest(null, "天气原因"));

        FarmTask cancelled = taskService.getTask(taskId);
        assertEquals(AppConstants.TASK_CANCELLED, cancelled.status());

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-002'", String.class);
        assertEquals(AppConstants.STATUS_IDLE, machineStatus);
    }

    @Test
    void crossTaskResourceCompetitionOnlyOneSucceeds() throws Exception {
        Long taskA = createPendingTask("收割A", "北田", 200.0, 10.0);
        Long taskB = createPendingTask("收割B", "南田", 150.0, 8.0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();

        for (int i = 0; i < 2; i++) {
            final Long tid = i == 0 ? taskA : taskB;
            final String label = i == 0 ? "A" : "B";
            pool.submit(() -> {
                try {
                    start.await();
                    taskService.confirmDispatch(tid, new DispatchRequest(
                            "NJ-2026-001", "周明",
                            "2026-07-25 08:00:00", "2026-07-25 18:00:00",
                            "race-" + label, null));
                    success.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getMessage().contains("时间窗")) {
                        conflict.incrementAndGet();
                    }
                } catch (Exception e) {
                    // transaction or other errors
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, success.get(), "only one task can win the same resource in same time window");
        assertEquals(1, conflict.get(), "the loser must get a clear time-window conflict error");

        Integer dispatchedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM farm_tasks WHERE machine_code='NJ-2026-001' AND status='已派单'", Integer.class);
        assertEquals(1, dispatchedCount, "exactly one task should have the resource assigned");
    }

    @Test
    void timeWindowConflictPreventsDoubleBooking() {
        Long task1 = createPendingTask("收割", "北田", 200.0, 10.0);
        taskService.confirmDispatch(task1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-25 08:00:00", "2026-07-25 18:00:00",
                "idem-t1", null));

        Long task2 = createPendingTask("耕地", "南田", 100.0, 5.0);
        BusinessException ex = assertThrows(BusinessException.class, () ->
                taskService.confirmDispatch(task2, new DispatchRequest(
                        "NJ-2026-001", "何燕",
                        "2026-07-25 10:00:00", "2026-07-25 15:00:00",
                        "idem-t2", null)));
        assertTrue(ex.getMessage().contains("时间窗"));
    }

    @Test
    void adjacentTimeWindowAllowed() {
        Long task1 = createPendingTask("收割", "北田", 200.0, 10.0);
        taskService.confirmDispatch(task1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-25 08:00:00", "2026-07-25 12:00:00",
                "idem-adj1", null));

        Long task2 = createPendingTask("耕地", "南田", 100.0, 5.0);
        assertDoesNotThrow(() ->
                taskService.confirmDispatch(task2, new DispatchRequest(
                        "NJ-2026-001", "何燕",
                        "2026-07-25 12:00:00", "2026-07-25 17:00:00",
                        "idem-adj2", null)));
    }

    @Test
    void idempotentDispatchReturnsExistingResult() {
        Long taskId = createPendingTask("施肥", "西田", 60.0, 3.0);
        DispatchRequest req = new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-26 08:00:00", "2026-07-26 11:00:00",
                "idem-key-123", null);

        Map<String, Object> r1 = taskService.confirmDispatch(taskId, req);
        assertEquals(false, r1.get("idempotent"));

        Map<String, Object> r2 = taskService.confirmDispatch(taskId, req);
        assertEquals(true, r2.get("idempotent"));

        Integer histCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_history WHERE task_id=? AND action='派单' AND idempotency_key='idem-key-123'", Integer.class, taskId);
        assertEquals(1, histCount);
    }

    @Test
    void idempotentStartCompleteCancelWork() {
        Long taskId = createPendingTask("植保", "试验田", 40.0, 2.0);
        taskService.confirmDispatch(taskId, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-26 14:00:00", "2026-07-26 16:00:00", "d1", null));

        ActionRequest startReq = new ActionRequest("start-key-1", null);
        Map<String, Object> s1 = taskService.startTask(taskId, startReq);
        assertEquals(false, s1.get("idempotent"));
        Map<String, Object> s2 = taskService.startTask(taskId, startReq);
        assertEquals(true, s2.get("idempotent"));

        Integer startHist = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_history WHERE task_id=? AND action='开工' AND idempotency_key='start-key-1'", Integer.class, taskId);
        assertEquals(1, startHist);

        ActionRequest completeReq = new ActionRequest("complete-key-1", null);
        Map<String, Object> c1 = taskService.completeTask(taskId, completeReq);
        assertEquals(false, c1.get("idempotent"));
        Map<String, Object> c2 = taskService.completeTask(taskId, completeReq);
        assertEquals(true, c2.get("idempotent"));
    }

    @Test
    void idempotencyKeyDoesNotCrossTasks() {
        Long taskA = createPendingTask("运输A", "甲地", 50.0, 2.0);
        Long taskB = createPendingTask("运输B", "乙地", 50.0, 2.0);

        taskService.confirmDispatch(taskA, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-27 08:00:00", "2026-07-27 10:00:00",
                "shared-key", null));

        assertDoesNotThrow(() ->
                taskService.confirmDispatch(taskB, new DispatchRequest(
                        "NJ-2026-002", "何燕",
                        "2026-07-27 10:00:00", "2026-07-27 12:00:00",
                        "shared-key", null)),
                "same idempotency key on different task+action must not conflict");

        FarmTask b = taskService.getTask(taskB);
        assertEquals(AppConstants.TASK_DISPATCHED, b.status());
    }

    @Test
    void concurrentSameTaskDispatchOnlyOneSucceeds() throws Exception {
        Long taskId = createPendingTask("抢单测试", "抢田", 150.0, 8.0);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(4);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failure = new AtomicInteger();

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    start.await();
                    taskService.confirmDispatch(taskId, new DispatchRequest(
                            idx % 2 == 0 ? "NJ-2026-001" : "NJ-2026-002",
                            idx % 2 == 0 ? "周明" : "何燕",
                            "2026-07-28 08:00:00", "2026-07-28 16:00:00",
                            "concurrent-" + idx, null));
                    success.incrementAndGet();
                } catch (Exception e) {
                    failure.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, success.get(), "exactly one concurrent dispatch must succeed");

        Integer histCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_history WHERE task_id=? AND action='派单'", Integer.class, taskId);
        assertEquals(1, histCount, "exactly one dispatch history entry");

        FarmTask task = taskService.getTask(taskId);
        assertEquals(AppConstants.TASK_DISPATCHED, task.status());
    }

    @Test
    void completeFreesResourceOnlyIfNoOtherActiveTask() {
        Long task1 = createPendingTask("任务1", "田1", 100.0, 5.0);
        taskService.confirmDispatch(task1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-25 08:00:00", "2026-07-25 12:00:00", "c1", null));

        Long task2 = createPendingTask("任务2", "田2", 100.0, 5.0);
        taskService.confirmDispatch(task2, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-25 12:00:00", "2026-07-25 17:00:00", "c2", null));

        taskService.startTask(task1, null);
        taskService.completeTask(task1, null);

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals(AppConstants.STATUS_WORKING, machineStatus,
                "after completing task1, machine still has task2 dispatched - should remain occupied");

        taskService.startTask(task2, null);
        machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals(AppConstants.STATUS_WORKING, machineStatus,
                "starting task2 should keep machine as working");

        taskService.completeTask(task2, null);
        machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals(AppConstants.STATUS_IDLE, machineStatus,
                "after completing all tasks, machine should be idle");
    }

    @Test
    void invalidStateTransitionsRejected() {
        Long taskId = createPendingTask("测试", "测试田", 50.0, 3.0);

        assertThrows(BusinessException.class, () -> taskService.startTask(taskId, null),
                "cannot start a pending task");
        assertThrows(BusinessException.class, () -> taskService.completeTask(taskId, null),
                "cannot complete a pending task");

        taskService.confirmDispatch(taskId, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-29 08:00:00", "2026-07-29 11:00:00", "s1", null));

        assertThrows(BusinessException.class, () -> taskService.updateTask(taskId,
                new TaskRequest("耕地", "新田", 50.0, 3.0, "中", null, null, null)),
                "cannot edit a dispatched task");
    }

    @Test
    void createWithDuplicateIdempotencyKeyReturnsExisting() {
        TaskRequest req = new TaskRequest("植保", "北田", 40.0, 2.0, "中", null, null, "create-idem-1");
        FarmTask t1 = taskService.createTask(req);
        FarmTask t2 = taskService.createTask(req);
        assertEquals(t1.id(), t2.id());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks WHERE idempotency_key='create-idem-1'", Long.class));
    }

    @Test
    void reassignUpdatesResources() {
        Long taskId = createPendingTask("深耕", "湖田", 180.0, 9.0);
        taskService.confirmDispatch(taskId, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-07-30 08:00:00", "2026-07-30 17:00:00", "r1", null));

        taskService.reassignTask(taskId, new DispatchRequest(
                "NJ-2026-002", "何燕",
                "2026-07-30 08:00:00", "2026-07-30 17:00:00", null, "驾驶员请假"));

        FarmTask task = taskService.getTask(taskId);
        assertEquals("NJ-2026-002", task.machineCode());
        assertEquals("何燕", task.driverName());

        List<DispatchHistory> history = taskService.getTaskHistory(taskId);
        assertTrue(history.stream().anyMatch(h -> "改派".equals(h.action())));
    }

    @Test
    void concurrentSameKeyDispatchReturnsIdempotentNotConflict() throws Exception {
        Long taskId = createPendingTask("并发同键", "同田", 80.0, 4.0);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(4);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger idempotent = new AtomicInteger();
        AtomicInteger failure = new AtomicInteger();

        for (int i = 0; i < 4; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    Map<String, Object> r = taskService.confirmDispatch(taskId, new DispatchRequest(
                            "NJ-2026-001", "周明",
                            "2026-08-01 08:00:00", "2026-08-01 12:00:00",
                            "same-key", null));
                    if (Boolean.TRUE.equals(r.get("idempotent"))) {
                        idempotent.incrementAndGet();
                    } else {
                        success.incrementAndGet();
                    }
                } catch (Exception e) {
                    failure.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, success.get(), "exactly one real dispatch");
        assertTrue(idempotent.get() >= 2, "others should return idempotent, not throw conflict");
        assertEquals(0, failure.get(), "no failures expected for same-key concurrent dispatch");

        Integer histCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_history WHERE task_id=? AND action='派单'", Integer.class, taskId);
        assertEquals(1, histCount);
    }

    @Test
    void batchReschedulePreviewShowsAffectedTasks() {
        Long t1 = createPendingTask("收割", "北田", 200.0, 10.0);
        taskService.confirmDispatch(t1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-02 08:00:00", "2026-08-02 18:00:00", "b1", null));

        Long t2 = createPendingTask("耕地", "南田", 100.0, 5.0);
        taskService.confirmDispatch(t2, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-03 08:00:00", "2026-08-03 13:00:00", "b2", null));

        Map<String, Object> preview = taskService.previewBatchReschedule("NJ-2026-001", null);
        assertEquals(2, ((Number) preview.get("affectedCount")).intValue());
        assertEquals(true, preview.get("allResolvable"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tasks = (List<Map<String, Object>>) preview.get("tasks");
        assertEquals(2, tasks.size());
    }

    @Test
    void batchRescheduleExecuteAtomicReassign() {
        Long t1 = createPendingTask("运输1", "东田", 50.0, 3.0);
        taskService.confirmDispatch(t1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-04 08:00:00", "2026-08-04 11:00:00", "e1", null));

        Map<String, Object> preview = taskService.previewBatchReschedule("NJ-2026-001", null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tasks = (List<Map<String, Object>>) preview.get("tasks");

        List<Map<String, Object>> assignments = tasks.stream().map(t -> {
            Map<String, Object> a = new java.util.LinkedHashMap<>();
            a.put("taskId", t.get("taskId"));
            a.put("machineCode", "NJ-2026-002");
            a.put("driverName", t.get("oldDriver"));
            return a;
        }).toList();

        Map<String, Object> result = taskService.executeBatchReschedule("NJ-2026-001", null, assignments, "batch-1");
        assertEquals(true, result.get("success"));
        assertEquals(1, ((Number) result.get("reassignedCount")).intValue());

        FarmTask updated = taskService.getTask(t1);
        assertEquals("NJ-2026-002", updated.machineCode());

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals("维修中", machineStatus, "broken machine should be marked as 维修中");
    }

    @Test
    void batchRescheduleRollsBackIfAnyTaskFails() {
        Long t1 = createPendingTask("运输X", "X田", 50.0, 3.0);
        taskService.confirmDispatch(t1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-05 08:00:00", "2026-08-05 11:00:00", "x1", null));

        Long blockingTask = createPendingTask("阻塞", "阻塞田", 60.0, 3.0);
        taskService.confirmDispatch(blockingTask, new DispatchRequest(
                "NJ-2026-002", "何燕",
                "2026-08-05 09:00:00", "2026-08-05 12:00:00", "blk", null));

        List<Map<String, Object>> assignments = List.of(
                Map.of("taskId", t1, "machineCode", "NJ-2026-002")
        );

        assertThrows(BusinessException.class, () ->
                taskService.executeBatchReschedule("NJ-2026-001", null, assignments, "batch-fail"));

        FarmTask unchanged = taskService.getTask(t1);
        assertEquals("NJ-2026-001", unchanged.machineCode(), "task should remain on original machine after rollback");

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals("空闲", machineStatus, "machine status should not change on rollback");
    }

    @Test
    void completeKeepsResourceOccupiedWithRemainingDispatchedTasks() {
        Long t1 = createPendingTask("任务A", "田A", 80.0, 4.0);
        Long t2 = createPendingTask("任务B", "田B", 60.0, 3.0);

        taskService.confirmDispatch(t1, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-06 08:00:00", "2026-08-06 12:00:00", "k1", null));
        taskService.confirmDispatch(t2, new DispatchRequest(
                "NJ-2026-001", "周明",
                "2026-08-06 12:00:00", "2026-08-06 15:00:00", "k2", null));

        taskService.startTask(t1, null);
        taskService.completeTask(t1, null);

        String machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals("作业中", machineStatus,
                "machine stays occupied when another dispatched task remains");

        taskService.startTask(t2, null);
        taskService.completeTask(t2, null);

        machineStatus = jdbc.queryForObject("SELECT status FROM machines WHERE code='NJ-2026-001'", String.class);
        assertEquals("空闲", machineStatus, "machine freed after all tasks complete");
    }

    private Long createPendingTask(String type, String field, double area, double hours) {
        FarmTask t = taskService.createTask(new TaskRequest(type, field, area, hours, "中", null, null, null));
        return t.id();
    }
}
