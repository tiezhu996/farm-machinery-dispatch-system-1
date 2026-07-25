package com.example.cyfarmsched.repository;

import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@Import({TaskRepository.class, CatalogRepository.class})
class TaskRepositoryTest {

    @Autowired TaskRepository tasks;
    @Autowired CatalogRepository catalog;

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 7, 24, 8, 0);
    private static final LocalDateTime T1 = LocalDateTime.of(2026, 7, 24, 12, 0);
    private static final LocalDateTime T2 = LocalDateTime.of(2026, 7, 24, 17, 0);

    private FarmTask insertTask(String no, LocalDateTime s, LocalDateTime e, String status,
                                String machine, Long driver) {
        FarmTask t = new FarmTask(null, no, "耕地", "北岭", 100, 6, status, "中",
                s, e, machine, driver, null, null, null, null, null, null, null, 0, null, null);
        return tasks.insert(t);
    }

    @Test
    void machineConflictDetectsOverlap() {
        FarmTask existing = insertTask("T1", T0, T2, "已派单", "NJ-001", 1L);
        List<FarmTask> conflicts = tasks.findMachineConflicts("NJ-001", T1, T2.plusHours(1), null);
        assertEquals(1, conflicts.size());
        assertEquals(existing.id(), conflicts.get(0).id());
    }

    @Test
    void adjacentWindowDoesNotConflict() {
        insertTask("T1", T0, T1, "已派单", "NJ-001", 1L);
        assertTrue(tasks.findMachineConflicts("NJ-001", T1, T2, null).isEmpty());
    }

    @Test
    void completedTaskDoesNotConflict() {
        insertTask("T1", T0, T2, "已完成", "NJ-001", 1L);
        assertTrue(tasks.findMachineConflicts("NJ-001", T1, T2, null).isEmpty());
    }

    @Test
    void cancelledTaskDoesNotConflict() {
        insertTask("T1", T0, T2, "已取消", "NJ-001", 1L);
        assertTrue(tasks.findMachineConflicts("NJ-001", T1, T2, null).isEmpty());
    }

    @Test
    void conflictExcludesSelfTask() {
        FarmTask t = insertTask("T1", T0, T2, "作业中", "NJ-001", 1L);
        assertTrue(tasks.findMachineConflicts("NJ-001", T0, T2, t.id()).isEmpty());
    }

    @Test
    void lockByIdReturnsTask() {
        FarmTask t = insertTask("T1", T0, T1, "待派单", null, null);
        FarmTask locked = tasks.lockById(t.id());
        assertNotNull(locked);
        assertEquals(t.id(), locked.id());
    }

    @Test
    void lockMachineReturnsMachine() {
        Machine m = catalog.lockMachine("NJ-001");
        assertNotNull(m);
        assertEquals("NJ-001", m.code());
    }

    @Test
    void lockMachineReturnsNullForMissing() {
        assertNull(catalog.lockMachine("NJ-999"));
    }

    @Test
    void scopedIdempotencyLookupByTaskAndAction() {
        FarmTask t = insertTask("T1", T0, T1, "待派单", null, null);
        tasks.insertHistory(new com.example.cyfarmsched.model.TaskDispatchHistory(
                null, t.id(), "DISPATCH", "待派单", "已派单", "NJ-001", 1L, "周明", null, "key-1", "系统",
                LocalDateTime.now()));
        assertTrue(tasks.findHistoryByIdempotencyKey(t.id(), "DISPATCH", "key-1").isPresent());
        assertTrue(tasks.findHistoryByIdempotencyKey(t.id(), "CANCEL", "key-1").isEmpty());
        assertTrue(tasks.findHistoryByIdempotencyKey(999L, "DISPATCH", "key-1").isEmpty());
    }

    @Test
    void countActiveTasksForMachineExcludesCancelledAndCompleted() {
        insertTask("T1", T0, T2, "已完成", "NJ-001", 1L);
        insertTask("T2", T0, T2, "已取消", "NJ-001", 1L);
        assertEquals(0, tasks.countActiveTasksForMachine("NJ-001", null));
        insertTask("T3", T0, T2, "作业中", "NJ-001", 1L);
        assertEquals(1, tasks.countActiveTasksForMachine("NJ-001", null));
    }

    @Test
    void recomputeDispatchedTaskSetsMachineToDispatched() {
        FarmTask t = insertTask("T1", T0, T2, "已派单", "NJ-001", 1L);
        catalog.recomputeMachineStatus("NJ-001", null);
        assertEquals("已派单", catalog.machineByCode("NJ-001").status());
        assertNotNull(catalog.machineByCode("NJ-001").currentTask());

        tasks.clearAssignmentAndTransition(t.id(), com.example.cyfarmsched.model.TaskStatus.DISPATCHED,
                com.example.cyfarmsched.model.TaskStatus.CANCELLED, 0);
        catalog.recomputeMachineStatus("NJ-001", t.id());
        assertEquals("空闲", catalog.machineByCode("NJ-001").status());
        assertNull(catalog.machineByCode("NJ-001").currentTask());
    }

    @Test
    void recomputeWorkingTaskSetsMachineToWorking() {
        insertTask("T1", T0, T2, "作业中", "NJ-001", 1L);
        catalog.recomputeMachineStatus("NJ-001", null);
        assertEquals("作业中", catalog.machineByCode("NJ-001").status());
    }

    @Test
    void recomputeWorkingTakesPrecedenceOverDispatched() {
        insertTask("T1", T0, T2, "作业中", "NJ-001", 1L);
        insertTask("T2", T0.plusHours(10), T2.plusHours(10), "已派单", "NJ-001", 1L);
        catalog.recomputeMachineStatus("NJ-001", null);
        assertEquals("作业中", catalog.machineByCode("NJ-001").status());
    }

    @Test
    void recomputeDispatchedDriverSetsDispatchedStatus() {
        insertTask("T1", T0, T2, "已派单", "NJ-001", 1L);
        catalog.recomputeDriverStatus(1L, null);
        assertEquals("已派单", catalog.driverById(1L).status());
    }

    @Test
    void recomputeDriverDoesNotOverrideRest() {
        insertTask("T1", T0, T2, "作业中", "NJ-001", 3L);
        catalog.recomputeDriverStatus(3L, null);
        assertEquals("休息", catalog.driverById(3L).status());
    }
}
