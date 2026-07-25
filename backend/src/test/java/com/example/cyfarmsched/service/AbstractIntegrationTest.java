package com.example.cyfarmsched.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
abstract class AbstractIntegrationTest {

    @Autowired
    protected JdbcTemplate jdbc;

    protected void createSchemaV2() {
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE machines (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "code VARCHAR(40) NOT NULL UNIQUE," +
                "name VARCHAR(120) NOT NULL," +
                "model VARCHAR(80) NOT NULL," +
                "horsepower INT NOT NULL," +
                "field_name VARCHAR(120) NOT NULL DEFAULT ''," +
                "status VARCHAR(40) NOT NULL DEFAULT '空闲'," +
                "qr_code VARCHAR(120) NOT NULL DEFAULT ''," +
                "work_hours DECIMAL(10,2) NOT NULL DEFAULT 0)");

        jdbc.execute("CREATE TABLE drivers (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "name VARCHAR(80) NOT NULL," +
                "license_no VARCHAR(80) NOT NULL," +
                "phone VARCHAR(40) NOT NULL," +
                "shift_name VARCHAR(40) NOT NULL DEFAULT '早班'," +
                "rest_day VARCHAR(40) NOT NULL DEFAULT '周日'," +
                "rating DECIMAL(3,2) NOT NULL DEFAULT 5.0," +
                "month_area_mu DECIMAL(10,2) NOT NULL DEFAULT 0," +
                "status VARCHAR(40) NOT NULL DEFAULT '空闲')");

        jdbc.execute("CREATE TABLE farm_tasks (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "task_type VARCHAR(40) NOT NULL," +
                "field_name VARCHAR(120) NOT NULL," +
                "area_mu DECIMAL(10,2) NOT NULL," +
                "estimated_hours DECIMAL(10,2) NOT NULL," +
                "status VARCHAR(40) NOT NULL DEFAULT '待派单'," +
                "priority VARCHAR(20) NOT NULL DEFAULT '中'," +
                "machine_code VARCHAR(40) DEFAULT NULL," +
                "driver_name VARCHAR(80) DEFAULT NULL," +
                "planned_start TIMESTAMP DEFAULT NULL," +
                "planned_end TIMESTAMP DEFAULT NULL," +
                "idempotency_key VARCHAR(128) DEFAULT NULL," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

        jdbc.execute("CREATE TABLE dispatch_history (" +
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

        jdbc.execute("CREATE TABLE work_records (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "machine_code VARCHAR(40) NOT NULL," +
                "driver_name VARCHAR(80) NOT NULL," +
                "work_date DATE NOT NULL," +
                "task_type VARCHAR(40) NOT NULL," +
                "actual_hours DECIMAL(10,2) NOT NULL," +
                "fuel_liters DECIMAL(10,2) NOT NULL," +
                "area_mu DECIMAL(10,2) NOT NULL," +
                "fuel_cost DECIMAL(10,2) NOT NULL DEFAULT 0)");

        jdbc.execute("CREATE TABLE maintenance_reminders (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "machine_code VARCHAR(40) NOT NULL," +
                "title VARCHAR(160) NOT NULL," +
                "due_date DATE NOT NULL," +
                "remaining_hours INT NOT NULL," +
                "level_name VARCHAR(40) NOT NULL," +
                "last_service_record VARCHAR(200) DEFAULT '')");
    }

    protected void createSchemaV1() {
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE machines (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "code VARCHAR(40) NOT NULL UNIQUE," +
                "name VARCHAR(120) NOT NULL," +
                "model VARCHAR(80) NOT NULL," +
                "horsepower INT NOT NULL," +
                "status VARCHAR(40) NOT NULL," +
                "qr_code VARCHAR(120) NOT NULL," +
                "work_hours DECIMAL(10,2) NOT NULL DEFAULT 0)");

        jdbc.execute("CREATE TABLE drivers (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "name VARCHAR(80) NOT NULL," +
                "license_no VARCHAR(80) NOT NULL," +
                "phone VARCHAR(40) NOT NULL)");

        jdbc.execute("CREATE TABLE farm_tasks (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "task_type VARCHAR(40) NOT NULL," +
                "field_name VARCHAR(120) NOT NULL," +
                "area_mu DECIMAL(10,2) NOT NULL," +
                "estimated_hours DECIMAL(10,2) NOT NULL," +
                "status VARCHAR(40) NOT NULL," +
                "recommended_machine VARCHAR(40)," +
                "recommended_driver VARCHAR(80))");

        jdbc.execute("CREATE TABLE work_records (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "machine_code VARCHAR(40) NOT NULL," +
                "driver_name VARCHAR(80) NOT NULL," +
                "work_date DATE NOT NULL," +
                "task_type VARCHAR(40) NOT NULL," +
                "actual_hours DECIMAL(10,2) NOT NULL," +
                "fuel_liters DECIMAL(10,2) NOT NULL," +
                "area_mu DECIMAL(10,2) NOT NULL)");

        jdbc.execute("CREATE TABLE maintenance_reminders (" +
                "id BIGINT PRIMARY KEY AUTO_INCREMENT," +
                "machine_code VARCHAR(40) NOT NULL," +
                "title VARCHAR(160) NOT NULL," +
                "due_date DATE NOT NULL," +
                "remaining_hours INT NOT NULL," +
                "level_name VARCHAR(40) NOT NULL)");

        jdbc.update("INSERT INTO farm_tasks(task_type, field_name, area_mu, estimated_hours, status, recommended_machine, recommended_driver) " +
                "VALUES ('耕地', '老田', 100.0, 5.0, '待派单', 'NJ-001', '张三')");

        jdbc.update("INSERT INTO drivers(name, license_no, phone) VALUES ('张三', 'X1', '138')");
    }

    protected void insertSeedData() {
        jdbc.update("INSERT INTO machines(code, name, model, horsepower, field_name, status, qr_code, work_hours) VALUES " +
                "('NJ-2026-001', '东方红 1804', 'LX1804', 180, '北岭', '空闲', 'QR001', 284.5)," +
                "('NJ-2026-002', '雷沃收割机', 'GE80S', 160, '南湾', '空闲', 'QR002', 412.0)," +
                "('NJ-2026-003', '中联履带', 'RK140', 140, '西坡', '维修中', 'QR003', 98.0)");

        jdbc.update("INSERT INTO drivers(name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status) VALUES " +
                "('周明', 'A2-111', '1380001', '早班', '周日', 4.8, 486.0, '空闲')," +
                "('何燕', 'B2-222', '1380002', '中班', '周三', 4.7, 318.0, '空闲')," +
                "('刘强', 'A1-333', '1380003', '夜班', '周五', 4.6, 402.0, '空闲')");
    }
}
