package com.example.cyfarmsched.migration;

import com.example.cyfarmsched.logger.AppLogger;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 演示数据播种器。与 schema 迁移严格分离：
 * <ul>
 *   <li>仅当开关 app.seed-demo=true（默认 false）时启用；</li>
 *   <li>仅当目标表为空时插入，绝不覆盖或混入既有数据；</li>
 *   <li>迁移逻辑本身不含任何演示数据，升级已有卷时不会引入 demo 行。</li>
 * </ul>
 */
@Component
public class DemoSeeder {

    private static final Logger log = AppLogger.getLogger(DemoSeeder.class);

    private final JdbcTemplate jdbc;
    private final boolean enabled;

    public DemoSeeder(JdbcTemplate jdbc, @Value("${app.seed-demo:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    public void seedIfEmpty() {
        if (!enabled) {
            log.info("demo seeding disabled (app.seed-demo=false)");
            return;
        }
        if (count("machines") == 0) {
            seedMachines();
        }
        if (count("drivers") == 0) {
            seedDrivers();
        }
        if (count("farm_tasks") == 0) {
            seedTasks();
        }
        if (count("track_points") == 0) {
            seedTracks();
        }
        if (count("work_records") == 0) {
            seedWorkRecords();
        }
        if (count("maintenance_reminders") == 0) {
            seedMaintenance();
        }
        log.info("demo seeding finished");
    }

    private int count(String table) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }

    private void seedMachines() {
        jdbc.update("INSERT INTO machines(code, name, model, purchased_at, horsepower, field_name, status, qr_code, photo_url, work_hours, current_task) VALUES "
                + "('NJ-2026-001','东方红 1804','LX1804','2023-03-12',180,'北岭 1 号田','作业中','QR-NJ-001','/assets/machine-tractor.jpg',284.5,'春耕翻地'),"
                + "('NJ-2026-002','雷沃谷神收割机','GE80S','2022-09-18',160,'南湾稻田','空闲','QR-NJ-002','/assets/machine-harvester.jpg',412.0,'可派单'),"
                + "('NJ-2026-003','中联履带拖拉机','RK140','2024-01-06',140,'西坡旱地','维修中','QR-NJ-003','/assets/machine-crawler.jpg',98.0,'液压检修'),"
                + "('NJ-2026-004','久保田收割机','PRO988','2021-07-20',150,'东河麦田','空闲','QR-NJ-004','/assets/machine-harvester.jpg',356.0,'可派单')");
    }

    private void seedDrivers() {
        jdbc.update("INSERT INTO drivers(code, name, license_no, phone, shift_name, rest_day, month_area_mu, rating, status) VALUES "
                + "('DR-001','周明','A2-4101811990','13800010001','早班','周日',486,4.8,'在岗'),"
                + "('DR-002','何燕','B2-4101811992','13800010002','中班','周三',318,4.7,'可派单'),"
                + "('DR-003','刘强','A1-4101811988','13800010003','夜班','周五',402,4.6,'休息'),"
                + "('DR-004','赵丹','A2-4101811995','13800010004','早班','周二',275,4.9,'可派单')");
    }

    private void seedTasks() {
        jdbc.update("INSERT INTO farm_tasks(task_type, field_name, area_mu, estimated_hours, status, priority, machine_code, driver_name, window_start, window_end) VALUES "
                + "('耕地','北岭 1 号田',180,9.5,'作业中','高','NJ-2026-001','周明','2026-07-25 08:00:00','2026-07-25 18:00:00'),"
                + "('播种','西坡旱地',96,6.0,'待派单','中',NULL,NULL,'2026-07-26 07:30:00','2026-07-26 14:00:00'),"
                + "('施肥','南湾稻田',132,5.5,'待派单','中',NULL,NULL,'2026-07-25 14:00:00','2026-07-25 20:00:00'),"
                + "('收割','东河麦田',210,11.0,'已完成','高','NJ-2026-004','赵丹','2026-07-24 06:30:00','2026-07-24 17:30:00'),"
                + "('深松','北岭 2 号田',150,7.0,'已派单','中','NJ-2026-002','何燕','2026-07-26 08:00:00','2026-07-26 15:00:00')");
    }

    private void seedTracks() {
        jdbc.update("INSERT INTO track_points(machine_code, task_type, captured_at, longitude, latitude, speed, field_boundary) VALUES "
                + "('NJ-2026-001','耕地','2026-07-25 08:10',116.316000,39.985000,8.2,'北岭 1 号田'),"
                + "('NJ-2026-001','耕地','2026-07-25 09:20',116.322000,39.988000,7.6,'北岭 1 号田'),"
                + "('NJ-2026-001','耕地','2026-07-25 10:30',116.329000,39.991000,8.8,'北岭 1 号田'),"
                + "('NJ-2026-004','收割','2026-07-24 15:00',116.301000,39.972000,6.4,'东河麦田')");
    }

    private void seedWorkRecords() {
        jdbc.update("INSERT INTO work_records(machine_code, driver_name, work_date, task_type, actual_hours, fuel_liters, area_mu, fuel_cost) VALUES "
                + "('NJ-2026-001','周明','2026-07-24','耕地',8.5,76,156,562.4),"
                + "('NJ-2026-002','何燕','2026-07-23','播种',5.8,43,88,318.2),"
                + "('NJ-2026-004','赵丹','2026-07-22','收割',10.2,91,203,673.4),"
                + "('NJ-2026-001','周明','2026-07-21','施肥',6.4,55,122,407.0)");
    }

    private void seedMaintenance() {
        jdbc.update("INSERT INTO maintenance_reminders(machine_code, title, due_date, remaining_hours, level_name, last_service_record) VALUES "
                + "('NJ-2026-001','100 小时换机油','2026-07-30',16,'warning','2026-07-10 已更换滤芯'),"
                + "('NJ-2026-003','液压系统复检','2026-07-27',0,'danger','2026-07-18 漏油维修'),"
                + "('NJ-2026-002','刀盘检查','2026-08-05',42,'normal','2026-07-05 例行保养')");
    }
}
