package com.example.cyfarmsched.config;

import com.example.cyfarmsched.logger.AppLogger;
import org.slf4j.Logger;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseMigration implements ApplicationRunner {
    private static final Logger log = AppLogger.getLogger(DatabaseMigration.class);
    private final JdbcTemplate jdbc;

    public DatabaseMigration(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("starting database migration...");
        try {
            migrateFarmTasks();
            migrateDrivers();
            migrateMachines();
            createDispatchHistory();
            createHistoryIndexes();
            log.info("database migration completed successfully");
        } catch (DataAccessException e) {
            log.error("database migration FAILED - service will not start. Error: {}", e.getMessage());
            throw e;
        }
    }

    private boolean columnExists(String table, String column) {
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE UPPER(TABLE_NAME)=UPPER(?) AND UPPER(COLUMN_NAME)=UPPER(?)",
                    Integer.class, table, column);
            return count != null && count > 0;
        } catch (Exception e) {
            try {
                jdbc.queryForObject("SELECT " + column + " FROM " + table + " WHERE 1=0", Object.class);
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
    }

    private boolean tableExists(String table) {
        try {
            jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE 1=0", Integer.class);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean indexExists(String table, String indexName) {
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE UPPER(TABLE_NAME)=UPPER(?) AND UPPER(INDEX_NAME)=UPPER(?)",
                    Integer.class, table, indexName);
            return count != null && count > 0;
        } catch (Exception e) {
            try {
                Integer count = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES WHERE UPPER(TABLE_NAME)=UPPER(?) AND UPPER(INDEX_NAME)=UPPER(?)",
                        Integer.class, table, indexName);
                return count != null && count > 0;
            } catch (Exception ex) {
                return false;
            }
        }
    }

    private void execSql(String sql) {
        jdbc.execute(sql);
    }

    private void addColumnIfMissing(String table, String column, String definition) {
        if (!columnExists(table, column)) {
            execSql("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            log.info("added column {}.{}", table, column);
        }
    }

    private void createIndexIfMissing(String table, String indexName, String columns) {
        if (!indexExists(table, indexName)) {
            execSql("CREATE INDEX " + indexName + " ON " + table + " (" + columns + ")");
            log.info("created index {} on {} ({})", indexName, table, columns);
        }
    }

    private void createUniqueIndexIfMissing(String table, String indexName, String columns) {
        if (!indexExists(table, indexName)) {
            execSql("CREATE UNIQUE INDEX " + indexName + " ON " + table + " (" + columns + ")");
            log.info("created unique index {} on {} ({})", indexName, table, columns);
        }
    }

    private void migrateFarmTasks() {
        if (!tableExists("farm_tasks")) {
            log.info("farm_tasks table does not exist yet, skipping migration");
            return;
        }

        boolean hasNewMachineCol = columnExists("farm_tasks", "machine_code");
        boolean hasOldMachineCol = columnExists("farm_tasks", "recommended_machine");

        if (hasOldMachineCol && !hasNewMachineCol) {
            log.info("migrating: recommended_machine -> machine_code");
            execSql("ALTER TABLE farm_tasks ADD COLUMN machine_code VARCHAR(40) DEFAULT NULL");
            execSql("UPDATE farm_tasks SET machine_code = recommended_machine WHERE recommended_machine IS NOT NULL");
        } else if (!hasNewMachineCol) {
            addColumnIfMissing("farm_tasks", "machine_code", "VARCHAR(40) DEFAULT NULL");
        }

        boolean hasNewDriverCol = columnExists("farm_tasks", "driver_name");
        boolean hasOldDriverCol = columnExists("farm_tasks", "recommended_driver");

        if (hasOldDriverCol && !hasNewDriverCol) {
            log.info("migrating: recommended_driver -> driver_name");
            execSql("ALTER TABLE farm_tasks ADD COLUMN driver_name VARCHAR(80) DEFAULT NULL");
            execSql("UPDATE farm_tasks SET driver_name = recommended_driver WHERE recommended_driver IS NOT NULL");
        } else if (!hasNewDriverCol) {
            addColumnIfMissing("farm_tasks", "driver_name", "VARCHAR(80) DEFAULT NULL");
        }

        addColumnIfMissing("farm_tasks", "priority", "VARCHAR(20) NOT NULL DEFAULT '中'");
        addColumnIfMissing("farm_tasks", "planned_start", "DATETIME DEFAULT NULL");
        addColumnIfMissing("farm_tasks", "planned_end", "DATETIME DEFAULT NULL");
        addColumnIfMissing("farm_tasks", "idempotency_key", "VARCHAR(128) DEFAULT NULL");
        addColumnIfMissing("farm_tasks", "created_at", "TIMESTAMP DEFAULT CURRENT_TIMESTAMP");
        addColumnIfMissing("farm_tasks", "updated_at", "TIMESTAMP DEFAULT CURRENT_TIMESTAMP");

        createIndexIfMissing("farm_tasks", "idx_task_status", "status");
        createIndexIfMissing("farm_tasks", "idx_task_machine", "machine_code");
        createIndexIfMissing("farm_tasks", "idx_task_driver", "driver_name");
        createIndexIfMissing("farm_tasks", "idx_task_window", "planned_start, planned_end");
        createUniqueIndexIfMissing("farm_tasks", "idx_task_idem", "idempotency_key");

        log.info("farm_tasks migration completed");
    }

    private void migrateDrivers() {
        if (!tableExists("drivers")) return;
        addColumnIfMissing("drivers", "month_area_mu", "DECIMAL(10,2) NOT NULL DEFAULT 0");
        addColumnIfMissing("drivers", "status", "VARCHAR(40) NOT NULL DEFAULT '空闲'");
        addColumnIfMissing("drivers", "shift_name", "VARCHAR(40) NOT NULL DEFAULT '早班'");
        addColumnIfMissing("drivers", "rest_day", "VARCHAR(40) NOT NULL DEFAULT '周日'");
        addColumnIfMissing("drivers", "rating", "DECIMAL(3,2) NOT NULL DEFAULT 5.0");
    }

    private void migrateMachines() {
        if (!tableExists("machines")) return;
        addColumnIfMissing("machines", "field_name", "VARCHAR(120) NOT NULL DEFAULT ''");
        addColumnIfMissing("machines", "status", "VARCHAR(40) NOT NULL DEFAULT '空闲'");
        addColumnIfMissing("machines", "qr_code", "VARCHAR(120) NOT NULL DEFAULT ''");
        addColumnIfMissing("machines", "work_hours", "DECIMAL(10,2) NOT NULL DEFAULT 0");
    }

    private void createDispatchHistory() {
        if (tableExists("dispatch_history")) {
            log.info("dispatch_history table already exists");
            return;
        }
        execSql("CREATE TABLE dispatch_history (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "task_id BIGINT NOT NULL," +
                "action VARCHAR(40) NOT NULL," +
                "from_status VARCHAR(40) DEFAULT NULL," +
                "to_status VARCHAR(40) NOT NULL," +
                "machine_code VARCHAR(40) DEFAULT NULL," +
                "driver_name VARCHAR(80) DEFAULT NULL," +
                "operator VARCHAR(80) DEFAULT '系统'," +
                "remark VARCHAR(500) DEFAULT NULL," +
                "idempotency_key VARCHAR(128) DEFAULT NULL," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        log.info("dispatch_history table created");
    }

    private void createHistoryIndexes() {
        createIndexIfMissing("dispatch_history", "idx_hist_task", "task_id");
        createIndexIfMissing("dispatch_history", "idx_hist_action", "action");
        createIndexIfMissing("dispatch_history", "idx_hist_idem", "idempotency_key");
        createUniqueIndexIfMissing("dispatch_history", "idx_hist_task_action_idem", "task_id, action, idempotency_key");
    }
}
