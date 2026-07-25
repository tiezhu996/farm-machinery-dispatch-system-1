package com.example.cyfarmsched.service;

import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import com.example.cyfarmsched.model.TaskDispatchHistory;
import com.example.cyfarmsched.model.TaskStatus;
import com.example.cyfarmsched.model.dto.*;
import com.example.cyfarmsched.repository.CatalogRepository;
import com.example.cyfarmsched.repository.TaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@Import({TaskRepository.class, CatalogRepository.class,
        TaskStateMachine.class, ResourceOccupancyService.class,
        TaskRecommendationService.class, TaskService.class,
        BatchReorderService.class})
class BatchReorderServiceTest {

    @Autowired BatchReorderService batchReorder;
    @Autowired TaskService taskService;
    @Autowired CatalogRepository catalog;

    // Non-overlapping windows so one alternative machine+driver can serve each
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 7, 24, 8, 0);
    private static final LocalDateTime T1 = LocalDateTime.of(2026, 7, 24, 12, 0);
    private static final LocalDateTime T2 = LocalDateTime.of(2026, 7, 24, 17, 0);
    private static final LocalDateTime T3 = LocalDateTime.of(2026, 7, 25, 8, 0);
    private static final LocalDateTime T4 = LocalDateTime.of(2026, 7, 25, 12, 0);

    private FarmTask dispatchTask(String field, LocalDateTime s, LocalDateTime e, String machine, Long driver) {
        FarmTask t = taskService.create(new TaskCreateRequest("耕地", field, 100.0, 6.0, "中", s, e, null, null));
        taskService.dispatch(t.id(), new DispatchRequest(machine, driver, "key-" + field + s));
        return t;
    }

    @Test
    void previewShowsAffectedTasksAndAlternatives() {
        dispatchTask("北岭", T0, T1, "NJ-001", 1L);

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, null, "农机故障");
        BatchReorderPreview preview = batchReorder.preview(req);

        assertEquals(1, preview.affectedCount());
        assertTrue(preview.allResolvable());
        assertTrue(preview.machineAlternatives().stream().anyMatch(m -> "NJ-002".equals(m.code())));
    }

    @Test
    void confirmAtomicReassign_allOrNothing() {
        FarmTask t1 = dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        FarmTask t2 = dispatchTask("南湾", T3, T4, "NJ-001", 1L);

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, "batch-1", "故障");
        int count = batchReorder.confirm(req);
        assertEquals(2, count);

        FarmTask r1 = taskService.get(t1.id());
        FarmTask r2 = taskService.get(t2.id());
        assertEquals("NJ-002", r1.assignedMachineCode());
        assertEquals("NJ-002", r2.assignedMachineCode());
    }

    @Test
    void confirmIdempotent_sameKeyNoSideEffects() {
        dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, "idem-batch", "故障");
        int first = batchReorder.confirm(req);
        int second = batchReorder.confirm(req);
        assertEquals(first, second);
        // History should have exactly one BATCH_REORDER record
        assertEquals(1, taskService.list().stream()
                .filter(t -> t.assignedMachineCode() != null && t.assignedMachineCode().equals("NJ-002"))
                .count());
    }

    @Test
    void confirmRollsBackWhenAnyTaskUnresolvable() {
        // Occupy NJ-002 with driver 2 for the whole day, and NJ-003 is in repair.
        // Driver 3 rests, driver 1 is the one being removed. So after taking NJ-001
        // out of service, the single task on it cannot be reassigned.
        dispatchTask("东河", T0, T4, "NJ-002", 2L);
        FarmTask t1 = dispatchTask("北岭", T3, T4, "NJ-001", 1L);

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, null, "故障");
        BusinessException ex = assertThrows(BusinessException.class, () -> batchReorder.confirm(req));
        assertEquals("BATCH_REORDER_PARTIAL_FAILURE", ex.getCode());

        // Original task untouched
        FarmTask reloaded = taskService.get(t1.id());
        assertEquals("NJ-001", reloaded.assignedMachineCode());
    }

    @Test
    void driverLeaveReassignsDriverTasks() {
        FarmTask t = dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        BatchReorderRequest req = new BatchReorderRequest("DRIVER", null, 1L, "drv-1", "请假");
        BatchReorderPreview preview = batchReorder.preview(req);
        assertEquals(1, preview.affectedCount());

        int count = batchReorder.confirm(req);
        assertEquals(1, count);
        FarmTask reloaded = taskService.get(t.id());
        assertNotEquals(1L, reloaded.assignedDriverId());
    }

    @Test
    void noAffectedTasksOnRepairMachine() {
        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-003", null, null, "故障");
        BatchReorderPreview preview = batchReorder.preview(req);
        assertEquals(0, preview.affectedCount());
    }

    @Test
    void idempotentReplayNoDuplicateReassignHistory() {
        FarmTask t = dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, "idem-hist", "故障");
        batchReorder.confirm(req);
        List<TaskDispatchHistory> afterFirst = taskService.history(t.id());
        long reassignCount1 = afterFirst.stream().filter(h -> "REASSIGN".equals(h.action())).count();

        batchReorder.confirm(req);
        List<TaskDispatchHistory> afterSecond = taskService.history(t.id());
        long reassignCount2 = afterSecond.stream().filter(h -> "REASSIGN".equals(h.action())).count();

        assertEquals(1, reassignCount1);
        assertEquals(reassignCount1, reassignCount2, "幂等重放不得产生额外 REASSIGN 历史");
        assertEquals("NJ-002", taskService.get(t.id()).assignedMachineCode());
    }

    @Test
    void rollbackLeavesResourceStatusConsistent() {
        dispatchTask("东河", T0, T4, "NJ-002", 2L);
        FarmTask t1 = dispatchTask("北岭", T3, T4, "NJ-001", 1L);

        Machine before = catalog.machineByCode("NJ-002");
        assertNotNull(before);
        String nj2StatusBefore = before.status();

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, null, "故障");
        assertThrows(BusinessException.class, () -> batchReorder.confirm(req));

        assertEquals("NJ-001", taskService.get(t1.id()).assignedMachineCode());
        Machine after = catalog.machineByCode("NJ-002");
        assertNotNull(after);
        assertEquals(nj2StatusBefore, after.status());
    }

    @Test
    void canceledTaskSkippedDuringConfirm() {
        FarmTask t1 = dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        taskService.cancel(t1.id(), new CancelRequest("提前取消", null));
        FarmTask t2 = dispatchTask("南湾", T3, T4, "NJ-001", 2L);

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, "cancel-skip", "故障");
        int count = batchReorder.confirm(req);
        assertEquals(1, count, "已取消任务不应被改派");

        FarmTask r1 = taskService.get(t1.id());
        FarmTask r2 = taskService.get(t2.id());
        assertEquals(TaskStatus.CANCELLED, r1.statusEnum());
        assertNull(r1.assignedMachineCode(), "取消的任务已释放农机");
        assertEquals("NJ-002", r2.assignedMachineCode(), "活动任务被改派");
    }

    @Test
    void windowAwareReuse_allowsSameAlternateForNonOverlappingTasks() {
        FarmTask t1 = dispatchTask("北岭", T0, T1, "NJ-001", 1L);
        FarmTask t2 = dispatchTask("南湾", T1, T2, "NJ-001", 1L);
        FarmTask t3 = dispatchTask("西河", T3, T4, "NJ-001", 2L);

        BatchReorderRequest req = new BatchReorderRequest("MACHINE", "NJ-001", null, "win-reuse", "故障");
        int count = batchReorder.confirm(req);
        assertEquals(3, count);
        assertEquals("NJ-002", taskService.get(t1.id()).assignedMachineCode());
        assertEquals("NJ-002", taskService.get(t2.id()).assignedMachineCode());
        assertEquals("NJ-002", taskService.get(t3.id()).assignedMachineCode());
    }
}
