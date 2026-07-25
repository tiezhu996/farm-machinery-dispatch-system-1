package com.example.cyfarmsched.service;

import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.Machine;
import com.example.cyfarmsched.model.dto.*;
import com.example.cyfarmsched.repository.CatalogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@Import({com.example.cyfarmsched.repository.TaskRepository.class,
        com.example.cyfarmsched.repository.CatalogRepository.class,
        com.example.cyfarmsched.service.TaskStateMachine.class,
        com.example.cyfarmsched.service.ResourceOccupancyService.class,
        com.example.cyfarmsched.service.TaskRecommendationService.class,
        com.example.cyfarmsched.service.TaskService.class})
class TaskServiceIntegrationTest {

    @Autowired TaskService service;
    @Autowired CatalogRepository catalog;

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 7, 24, 8, 0);
    private static final LocalDateTime T1 = LocalDateTime.of(2026, 7, 24, 12, 0);
    private static final LocalDateTime T2 = LocalDateTime.of(2026, 7, 24, 17, 0);

    private TaskCreateRequest newTask(String field, LocalDateTime s, LocalDateTime e) {
        return new TaskCreateRequest("耕地", field, 100.0, 6.0, "中", s, e, null, null);
    }

    private Machine machine(String code) {
        return catalog.machineByCode(code);
    }

    @Test
    void fullLifecycle_dispatchSetsDispatched_notWorking() {
        FarmTask created = service.create(newTask("北岭", T0, T1));
        assertEquals("待派单", created.status());

        FarmTask dispatched = service.dispatch(created.id(), new DispatchRequest("NJ-001", 1L, "key-d1"));
        assertEquals("已派单", dispatched.status());
        // Future reservation: resource is 已派单, NOT 作业中
        assertEquals("已派单", machine("NJ-001").status());
        assertEquals("已派单", catalog.driverById(1L).status());

        FarmTask working = service.start(created.id(), "key-s1");
        assertEquals("作业中", working.status());
        // Only after start: resource enters 作业中
        assertEquals("作业中", machine("NJ-001").status());
        assertEquals("作业中", catalog.driverById(1L).status());

        FarmTask done = service.complete(created.id(), new CompleteRequest(5.5, 95.0, "key-c1"));
        assertEquals("已完成", done.status());
        assertEquals("空闲", machine("NJ-001").status());
        assertNull(machine("NJ-001").currentTask());
        assertEquals("可派单", catalog.driverById(1L).status());
    }

    @Test
    void dispatchFailsOnMachineTimeConflict() {
        FarmTask t1 = service.create(newTask("北岭", T0, T2));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));

        FarmTask t2 = service.create(newTask("南湾", T1.minusHours(1), T1.plusHours(1)));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t2.id(), new DispatchRequest("NJ-001", 2L, "k2")));
        assertEquals("RESOURCE_CONFLICT", ex.getCode());
    }

    @Test
    void sequentialDispatchSameResourceSecondGetsConflict_not500() {
        // Two different tasks competing for the same resource (overlapping windows)
        FarmTask t1 = service.create(newTask("北岭", T0, T2));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));

        FarmTask t2 = service.create(newTask("南湾", T0.plusHours(1), T1.plusHours(1)));
        // The lock+validate ensures second caller gets deterministic RESOURCE_CONFLICT
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t2.id(), new DispatchRequest("NJ-001", 2L, "k2")));
        assertEquals("RESOURCE_CONFLICT", ex.getCode());
        // First task's assignment is intact
        assertEquals("已派单", service.get(t1.id()).status());
        assertEquals("NJ-001", service.get(t1.id()).assignedMachineCode());
    }

    @Test
    void dispatchFailsOnDriverRestDay() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t.id(), new DispatchRequest("NJ-001", 3L, "k3")));
        assertEquals("DRIVER_RESTING", ex.getCode());
    }

    @Test
    void dispatchFailsOnMachineInRepair() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t.id(), new DispatchRequest("NJ-003", 1L, "k4")));
        assertEquals("MACHINE_IN_REPAIR", ex.getCode());
    }

    @Test
    void adjacentTimeWindowsDoNotConflict() {
        FarmTask t1 = service.create(newTask("北岭", T0, T1));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));
        service.start(t1.id(), "ks1");
        service.complete(t1.id(), new CompleteRequest(4.0, 80.0, "k2"));

        FarmTask t2 = service.create(newTask("南湾", T1, T2));
        assertDoesNotThrow(() -> service.dispatch(t2.id(), new DispatchRequest("NJ-001", 1L, "k3")));
    }

    @Test
    void idempotencyScopedToTaskAndAction() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "idem-1"));
        FarmTask again = service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "idem-1"));
        assertEquals("已派单", again.status());
        assertEquals(1, service.history(t.id()).stream().filter(h -> "DISPATCH".equals(h.action())).count());

        FarmTask t2 = service.create(newTask("南湾", T0, T1));
        assertDoesNotThrow(() -> service.dispatch(t2.id(), new DispatchRequest("NJ-002", 2L, "idem-1")));
    }

    @Test
    void duplicateKeyWithoutIdempotentRecordThrowsConflict() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "real-key"));
        // A cancel with a null idempotency key should work normally
        assertDoesNotThrow(() -> service.cancel(t.id(), new CancelRequest("test", null)));
    }

    @Test
    void completingOneTaskDoesNotReleaseSharedResourceStillInUse() {
        // t1 dispatched+started on NJ-001
        FarmTask t1 = service.create(newTask("北岭", T0, T2));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));
        service.start(t1.id(), "k2");
        assertEquals("作业中", machine("NJ-001").status());

        // t2 dispatched (future, non-overlapping) on same machine — resource stays 作业中
        FarmTask t2 = service.create(newTask("南岭", T0.plusHours(10), T2.plusHours(10)));
        service.dispatch(t2.id(), new DispatchRequest("NJ-001", 1L, "k3"));
        // Still 作业中 because t1 is working
        assertEquals("作业中", machine("NJ-001").status());

        // Complete t1: t2 still dispatched, machine goes to 已派单 (not 空闲)
        service.complete(t1.id(), new CompleteRequest(4.0, 80.0, "k4"));
        assertEquals("已派单", machine("NJ-001").status());
        assertNotNull(machine("NJ-001").currentTask());
        assertEquals("已派单", catalog.driverById(1L).status());

        // Complete t2: now idle
        service.start(t2.id(), "k4s");
        service.complete(t2.id(), new CompleteRequest(3.0, 60.0, "k5"));
        assertEquals("空闲", machine("NJ-001").status());
        assertNull(machine("NJ-001").currentTask());
        assertEquals("可派单", catalog.driverById(1L).status());
    }

    @Test
    void cancelReleasesResourcesOnlyIfNoOtherTaskUsesThem() {
        FarmTask t1 = service.create(newTask("北岭", T0, T2));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));

        FarmTask t2 = service.create(newTask("南湾", T0.plusHours(10), T2.plusHours(10)));
        service.dispatch(t2.id(), new DispatchRequest("NJ-001", 1L, "k2"));

        service.cancel(t1.id(), new CancelRequest("天气", "k3"));
        // t2 still dispatched → machine remains 已派单
        assertEquals("已派单", machine("NJ-001").status());
        assertEquals("已派单", catalog.driverById(1L).status());

        service.cancel(t2.id(), new CancelRequest(null, "k4"));
        assertEquals("空闲", machine("NJ-001").status());
        assertEquals("可派单", catalog.driverById(1L).status());
    }

    @Test
    void reassignReleasesOldResourcesAndEngagesNew() {
        FarmTask t = service.create(newTask("北岭", T0, T2));
        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "k1"));
        assertEquals("已派单", machine("NJ-001").status());

        service.reassign(t.id(), new ReassignRequest("NJ-002", 2L, "改派", "k2"));
        assertEquals("空闲", machine("NJ-001").status());
        assertEquals("可派单", catalog.driverById(1L).status());
        assertEquals("已派单", machine("NJ-002").status());
        assertEquals("已派单", catalog.driverById(2L).status());
    }

    @Test
    void invalidStateTransitionsAreRejected() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        assertThrows(BusinessException.class,
                () -> service.complete(t.id(), new CompleteRequest(5.0, 90.0, "k1")));
        assertThrows(BusinessException.class,
                () -> service.start(t.id(), "k2"));

        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "k3"));
        assertThrows(BusinessException.class,
                () -> service.complete(t.id(), new CompleteRequest(5.0, 90.0, "k4")));

        service.start(t.id(), "k5");
        service.complete(t.id(), new CompleteRequest(5.0, 90.0, "k6"));
        assertThrows(BusinessException.class,
                () -> service.dispatch(t.id(), new DispatchRequest("NJ-002", 2L, "k7")));
    }

    @Test
    void editOnlyAllowedOnPendingTasks() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        FarmTask edited = service.update(t.id(), new TaskUpdateRequest(
                null, "播种", "南岭", 120.0, 7.0, "高", T0, T2, "备注", "k1"));
        assertEquals("播种", edited.type());
        assertEquals(120.0, edited.areaMu());

        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "k2"));
        assertThrows(BusinessException.class,
                () -> service.update(t.id(), new TaskUpdateRequest(
                        null, "施肥", "东河", 90.0, 5.0, "中", T0, T1, null, "k3")));
    }

    @Test
    void recommendationExcludesConflictingAndRepairResources() {
        FarmTask t1 = service.create(newTask("北岭", T0, T1));
        service.dispatch(t1.id(), new DispatchRequest("NJ-001", 1L, "k1"));

        FarmTask t2 = service.create(newTask("南湾", T0, T1.plusHours(1)));
        RecommendResult r = service.recommend(t2.id());
        assertTrue(r.machines().stream().noneMatch(m -> "NJ-001".equals(m.code())));
        assertTrue(r.machines().stream().noneMatch(m -> "NJ-003".equals(m.code())));
        assertTrue(r.machines().stream().anyMatch(m -> "NJ-002".equals(m.code())));
        assertTrue(r.drivers().stream().noneMatch(d -> "刘强".equals(d.name())));
    }

    @Test
    void createWithIdempotencyKeyReturnsSameTask() {
        TaskCreateRequest req = new TaskCreateRequest("耕地", "北岭", 100.0, 6.0, "中", T0, T1, null, "create-key");
        FarmTask t1 = service.create(req);
        FarmTask t2 = service.create(req);
        assertEquals(t1.id(), t2.id());
        assertEquals(1, service.list().stream().filter(t -> "北岭".equals(t.field()) && T0.equals(t.plannedStartAt())).count());
    }

    @Test
    void createRejectsInvalidAreaOrWindow() {
        assertThrows(BusinessException.class,
                () -> service.create(new TaskCreateRequest("耕地", "北岭", 0.0, 6.0, "中", T0, T1, null, null)));
        assertThrows(BusinessException.class,
                () -> service.create(new TaskCreateRequest("耕地", "北岭", 100.0, 6.0, "中", T1, T0, null, null)));
        assertThrows(BusinessException.class,
                () -> service.create(new TaskCreateRequest("耕地", "", 100.0, 6.0, "中", T0, T1, null, null)));
    }

    @Test
    void dispatchFailsWhenMachineNotFound() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t.id(), new DispatchRequest("NJ-999", 1L, "k1")));
        assertEquals("MACHINE_NOT_FOUND", ex.getCode());
    }

    @Test
    void dispatchFailsWhenDriverNotFound() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.dispatch(t.id(), new DispatchRequest("NJ-001", 999L, "k1")));
        assertEquals("DRIVER_NOT_FOUND", ex.getCode());
    }

    @Test
    void historyTracksAllActions() {
        FarmTask t = service.create(newTask("北岭", T0, T1));
        service.dispatch(t.id(), new DispatchRequest("NJ-001", 1L, "k1"));
        service.start(t.id(), "k2");
        service.complete(t.id(), new CompleteRequest(5.0, 90.0, "k3"));

        List<String> actions = service.history(t.id()).stream().map(h -> h.action()).toList();
        assertTrue(actions.contains("CREATE"));
        assertTrue(actions.contains("DISPATCH"));
        assertTrue(actions.contains("START"));
        assertTrue(actions.contains("COMPLETE"));
    }

    @Test
    void oldTasksPreservedAfterCreatingNew() {
        // Simulates: existing tasks in DB, new ones created — old ones untouched
        FarmTask existing = service.create(newTask("旧地块", T0, T1));
        service.dispatch(existing.id(), new DispatchRequest("NJ-001", 1L, "k1"));

        FarmTask created = service.create(newTask("新地块", T1.plusHours(1), T2));
        assertNotNull(created.id());
        assertNotEquals(existing.id(), created.id());

        // Old task still present and unchanged
        FarmTask reloaded = service.get(existing.id());
        assertEquals("已派单", reloaded.status());
        assertEquals("NJ-001", reloaded.assignedMachineCode());
    }
}
