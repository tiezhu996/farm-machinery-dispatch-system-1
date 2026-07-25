package com.example.cyfarmsched.service;

import com.example.cyfarmsched.config.DatabaseMigration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseMigrationTest extends AbstractIntegrationTest {

    @Autowired
    private DatabaseMigration migration;

    @Test
    void migratesFromV1SchemaPreservingOldTasks() {
        createSchemaV1();
        migration.run(null);

        Integer taskCount = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks", Integer.class);
        assertEquals(1, taskCount);

        Map<String, Object> task = jdbc.queryForMap("SELECT * FROM farm_tasks WHERE id = 1");
        assertEquals("耕地", task.get("TASK_TYPE"));
        assertEquals("老田", task.get("FIELD_NAME"));
        assertEquals(100.0, ((Number) task.get("AREA_MU")).doubleValue(), 0.01);
        assertEquals(5.0, ((Number) task.get("ESTIMATED_HOURS")).doubleValue(), 0.01);
        assertEquals("待派单", task.get("STATUS"));
        assertEquals("NJ-001", task.get("MACHINE_CODE"));
        assertEquals("张三", task.get("DRIVER_NAME"));

        Integer historyExists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_NAME) = 'DISPATCH_HISTORY'",
                Integer.class);
        assertEquals(1, historyExists, "dispatch_history table should exist after migration");
    }

    @Test
    void createsDispatchHistoryTable() {
        createSchemaV1();
        migration.run(null);

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM dispatch_history", Integer.class);
        assertEquals(0, count);
    }

    @Test
    void migrationIsIdempotent() {
        createSchemaV1();
        migration.run(null);
        migration.run(null);
        migration.run(null);

        Integer taskCount = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks", Integer.class);
        assertEquals(1, taskCount);
    }

    @Test
    void alreadyV2SchemaIsNoOp() {
        createSchemaV2();
        jdbc.update("INSERT INTO farm_tasks(task_type, field_name, area_mu, estimated_hours, status) VALUES ('测试', '测试田', 50, 3, '待派单')");
        migration.run(null);

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM farm_tasks", Integer.class);
        assertEquals(1, count);
    }

    @Test
    void migratesDriversTableAddingMissingColumns() {
        createSchemaV1();
        migration.run(null);

        Map<String, Object> driver = jdbc.queryForMap("SELECT * FROM drivers LIMIT 1");
        assertNotNull(driver.get("STATUS"));
    }
}
