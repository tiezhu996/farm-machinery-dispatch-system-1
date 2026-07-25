-- ============================================================
-- V2: Evolution from demo dispatch to persistent closed-loop.
-- Idempotent on MySQL 8.0. Safe to run on:
--   (a) fresh DB after V1  (creates new tables/columns/indexes, no business data)
--   (b) pre-existing demo DB  (adds columns, new tables, preserves all old tasks)
-- No demo business data is written. Existing tasks/records are preserved.
-- Safe to retry after partial failure: all DDL uses IF NOT EXISTS /
-- INFORMATION_SCHEMA guards so re-running converges to the same state.
-- ============================================================

-- 1. Ensure new tables exist
CREATE TABLE IF NOT EXISTS task_dispatch_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  action VARCHAR(40) NOT NULL,
  from_status VARCHAR(40),
  to_status VARCHAR(40),
  machine_code VARCHAR(40),
  driver_id BIGINT,
  driver_name VARCHAR(80),
  reason VARCHAR(300),
  idempotency_key VARCHAR(80),
  operator VARCHAR(80) DEFAULT '系统',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  KEY idx_history_task (task_id, created_at)
);

CREATE TABLE IF NOT EXISTS track_points (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  machine_code VARCHAR(40) NOT NULL,
  task_type VARCHAR(40) NOT NULL,
  captured_at VARCHAR(40) NOT NULL,
  longitude DECIMAL(10,6) NOT NULL,
  latitude DECIMAL(10,6) NOT NULL,
  speed DECIMAL(6,2) NOT NULL,
  field_boundary VARCHAR(120)
);

CREATE TABLE IF NOT EXISTS dashboard_items (
  id VARCHAR(40) PRIMARY KEY,
  title VARCHAR(120) NOT NULL,
  description VARCHAR(255) NOT NULL,
  status VARCHAR(40) NOT NULL,
  score INT NOT NULL
);

CREATE TABLE IF NOT EXISTS schema_migrations (
  version VARCHAR(40) PRIMARY KEY,
  applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 2. Idempotent column additions on machines
SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='machines' AND COLUMN_NAME='purchased_at');
SET @s := IF(@c=0, 'ALTER TABLE machines ADD COLUMN purchased_at DATE NULL AFTER qr_code', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='machines' AND COLUMN_NAME='photo_url');
SET @s := IF(@c=0, 'ALTER TABLE machines ADD COLUMN photo_url VARCHAR(255) NULL AFTER purchased_at', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='machines' AND COLUMN_NAME='current_task');
SET @s := IF(@c=0, 'ALTER TABLE machines ADD COLUMN current_task VARCHAR(160) NULL AFTER work_hours', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='machines' AND COLUMN_NAME='created_at');
SET @s := IF(@c=0, 'ALTER TABLE machines ADD COLUMN created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='machines' AND COLUMN_NAME='updated_at');
SET @s := IF(@c=0, 'ALTER TABLE machines ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. Idempotent column additions on drivers
SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='drivers' AND COLUMN_NAME='rating');
SET @s := IF(@c=0, 'ALTER TABLE drivers ADD COLUMN rating DECIMAL(3,2) NOT NULL DEFAULT 5.00 AFTER rest_day', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='drivers' AND COLUMN_NAME='month_area_mu');
SET @s := IF(@c=0, 'ALTER TABLE drivers ADD COLUMN month_area_mu DECIMAL(10,2) NOT NULL DEFAULT 0 AFTER rating', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='drivers' AND COLUMN_NAME='status');
SET @s := IF(@c=0, 'ALTER TABLE drivers ADD COLUMN status VARCHAR(40) NOT NULL DEFAULT ''可派单'' AFTER month_area_mu', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='drivers' AND COLUMN_NAME='created_at');
SET @s := IF(@c=0, 'ALTER TABLE drivers ADD COLUMN created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='drivers' AND COLUMN_NAME='updated_at');
SET @s := IF(@c=0, 'ALTER TABLE drivers ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. Idempotent column additions on farm_tasks
SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='task_no');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN task_no VARCHAR(40) NULL AFTER id', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='priority');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN priority VARCHAR(20) NOT NULL DEFAULT ''中'' AFTER status', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='planned_start_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN planned_start_at DATETIME NULL AFTER priority', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='planned_end_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN planned_end_at DATETIME NULL AFTER planned_start_at', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='assigned_machine_code');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN assigned_machine_code VARCHAR(40) NULL AFTER planned_end_at', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='assigned_driver_id');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN assigned_driver_id BIGINT NULL AFTER assigned_machine_code', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='actual_start_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN actual_start_at DATETIME NULL AFTER assigned_driver_id', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='actual_end_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN actual_end_at DATETIME NULL AFTER actual_start_at', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='actual_hours');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN actual_hours DECIMAL(10,2) NULL AFTER actual_end_at', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='actual_area_mu');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN actual_area_mu DECIMAL(10,2) NULL AFTER actual_hours', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='notes');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN notes VARCHAR(500) NULL AFTER actual_area_mu', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='idempotency_key');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN idempotency_key VARCHAR(80) NULL AFTER notes', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='version');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN version INT NOT NULL DEFAULT 0 AFTER idempotency_key', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='created_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND COLUMN_NAME='updated_at');
SET @s := IF(@c=0, 'ALTER TABLE farm_tasks ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. Idempotent indexes on farm_tasks
SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND INDEX_NAME='idx_task_status_window');
SET @s := IF(@i=0, 'ALTER TABLE farm_tasks ADD INDEX idx_task_status_window (status, planned_start_at, planned_end_at)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND INDEX_NAME='idx_task_machine_window');
SET @s := IF(@i=0, 'ALTER TABLE farm_tasks ADD INDEX idx_task_machine_window (assigned_machine_code, status, planned_start_at, planned_end_at)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND INDEX_NAME='idx_task_driver_window');
SET @s := IF(@i=0, 'ALTER TABLE farm_tasks ADD INDEX idx_task_driver_window (assigned_driver_id, status, planned_start_at, planned_end_at)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND INDEX_NAME='uniq_task_no');
SET @s := IF(@i=0, 'ALTER TABLE farm_tasks ADD UNIQUE INDEX uniq_task_no (task_no)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='farm_tasks' AND INDEX_NAME='uniq_task_idempotency');
SET @s := IF(@i=0, 'ALTER TABLE farm_tasks ADD UNIQUE INDEX uniq_task_idempotency (idempotency_key)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='task_dispatch_history' AND INDEX_NAME='idx_history_task');
SET @s := IF(@i=0, 'ALTER TABLE task_dispatch_history ADD INDEX idx_history_task (task_id, created_at)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='task_dispatch_history' AND INDEX_NAME='uniq_history_idem_action');
SET @s := IF(@i=0, 'ALTER TABLE task_dispatch_history ADD UNIQUE INDEX uniq_history_idem_action (task_id, action, idempotency_key)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. Add fuel_cost to work_records if missing
SET @c := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='work_records' AND COLUMN_NAME='fuel_cost');
SET @s := IF(@c=0, 'ALTER TABLE work_records ADD COLUMN fuel_cost DECIMAL(10,2) NOT NULL DEFAULT 0 AFTER area_mu', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @i := (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='work_records' AND INDEX_NAME='idx_record_date');
SET @s := IF(@i=0, 'ALTER TABLE work_records ADD INDEX idx_record_date (work_date)', 'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 7. Backfill task_no for old tasks
UPDATE farm_tasks SET task_no = CONCAT('LEGACY-', id) WHERE task_no IS NULL OR task_no = '';

-- 8. Ensure planned_start_at / planned_end_at are NOT NULL; give legacy tasks a default window
UPDATE farm_tasks SET planned_start_at = COALESCE(planned_start_at, CONCAT(CURDATE(), ' 08:00:00')) WHERE planned_start_at IS NULL;
UPDATE farm_tasks SET planned_end_at = COALESCE(planned_end_at, CONCAT(CURDATE(), ' 17:00:00')) WHERE planned_end_at IS NULL;

-- 9. Normalize status to unified five-state
UPDATE farm_tasks SET status = '待派单'
  WHERE status NOT IN ('待派单','已派单','作业中','已完成','已取消');

-- 10. Backfill CREATE history for existing tasks that have none
INSERT INTO task_dispatch_history (task_id, action, from_status, to_status, machine_code, driver_id, reason, operator, created_at)
SELECT t.id, 'CREATE', NULL, '待派单', NULL, NULL, '升级补录', '系统', COALESCE(t.created_at, NOW())
FROM farm_tasks t
WHERE NOT EXISTS (SELECT 1 FROM task_dispatch_history h WHERE h.task_id = t.id AND h.action = 'CREATE');

-- 11. Backfill DISPATCH history for tasks already assigned
INSERT INTO task_dispatch_history (task_id, action, from_status, to_status, machine_code, driver_id, reason, operator, created_at)
SELECT t.id, 'DISPATCH', '待派单', '已派单', t.assigned_machine_code, t.assigned_driver_id, '升级补录', '系统', COALESCE(t.created_at, NOW())
FROM farm_tasks t
WHERE t.assigned_machine_code IS NOT NULL
  AND t.status IN ('已派单','作业中','已完成')
  AND NOT EXISTS (SELECT 1 FROM task_dispatch_history h WHERE h.task_id = t.id AND h.action = 'DISPATCH');

-- 12. Backfill START history for tasks with actual_start_at
INSERT INTO task_dispatch_history (task_id, action, from_status, to_status, machine_code, driver_id, reason, operator, created_at)
SELECT t.id, 'START', '已派单', '作业中', t.assigned_machine_code, t.assigned_driver_id, '升级补录', '系统', t.actual_start_at
FROM farm_tasks t
WHERE t.actual_start_at IS NOT NULL
  AND t.status IN ('作业中','已完成')
  AND NOT EXISTS (SELECT 1 FROM task_dispatch_history h WHERE h.task_id = t.id AND h.action = 'START');

-- 13. Backfill COMPLETE history for tasks already completed
INSERT INTO task_dispatch_history (task_id, action, from_status, to_status, machine_code, driver_id, reason, operator, created_at)
SELECT t.id, 'COMPLETE', '作业中', '已完成', t.assigned_machine_code, t.assigned_driver_id, '升级补录', '系统', COALESCE(t.actual_end_at, NOW())
FROM farm_tasks t
WHERE t.status = '已完成'
  AND NOT EXISTS (SELECT 1 FROM task_dispatch_history h WHERE h.task_id = t.id AND h.action = 'COMPLETE');

-- 14. Seed dashboard_items reference data (idempotent)
INSERT IGNORE INTO dashboard_items(id, title, description, status, score) VALUES
('module-1', '农机档案', '唯一编号、二维码、照片和状态筛选', '运行中', 92),
('module-2', '任务调度', '推荐空闲农机和驾驶员并支持派单/改派/取消', '运行中', 96),
('module-3', '轨迹地图', '实时位置、历史轨迹和地块边界', '运行中', 88),
('module-4', '作业统计', '日报、月报、油耗成本和面积统计', '运行中', 91),
('module-5', '保养提醒', '按工时和日历周期生成预警', '运行中', 87),
('module-6', '驾驶员', '证照、排班、评价和历史作业量', '运行中', 89),
('module-7', '调度看板', '待办、空闲、作业中和七日趋势', '运行中', 95);

-- 15. Reconcile machine/driver resource status with task assignments.
--     Semantics: WORKING task -> resource 作业中; DISPATCHED-only -> 已派单; else 空闲/可派单.
--     Repair/rest statuses are never overwritten.
--     Uses temp tables to avoid MySQL error 1093 (cannot reference target table in subquery).

DROP TEMPORARY TABLE IF EXISTS _machine_status;
CREATE TEMPORARY TABLE _machine_status (
  code VARCHAR(40) PRIMARY KEY,
  new_status VARCHAR(40),
  new_task VARCHAR(160)
);
INSERT INTO _machine_status (code, new_status, new_task)
SELECT m.code,
  CASE WHEN MAX(CASE WHEN t.status = '作业中' THEN 1 ELSE 0 END) = 1 THEN '作业中'
       WHEN MAX(CASE WHEN t.status = '已派单' THEN 1 ELSE 0 END) = 1 THEN '已派单'
       ELSE '空闲' END,
  NULL
FROM machines m
LEFT JOIN farm_tasks t ON t.assigned_machine_code = m.code AND t.status IN ('作业中','已派单')
GROUP BY m.code;

-- Set current_task from the earliest active assignment (working before dispatched)
UPDATE _machine_status ms
JOIN farm_tasks t ON t.assigned_machine_code = ms.code AND t.status = '作业中'
SET ms.new_task = CONCAT(t.task_type, '·', t.field_name)
WHERE ms.new_status = '作业中';
UPDATE _machine_status ms
JOIN farm_tasks t ON t.assigned_machine_code = ms.code AND t.status = '已派单'
SET ms.new_task = CONCAT(t.task_type, '·', t.field_name)
WHERE ms.new_status = '已派单' AND ms.new_task IS NULL;

UPDATE machines m
JOIN _machine_status x ON x.code = m.code
SET m.status = CASE WHEN m.status = '维修中' THEN m.status ELSE x.new_status END,
    m.current_task = CASE WHEN m.status = '维修中' THEN m.current_task ELSE x.new_task END;

DROP TEMPORARY TABLE IF EXISTS _driver_status;
CREATE TEMPORARY TABLE _driver_status (
  id BIGINT PRIMARY KEY,
  new_status VARCHAR(40)
);
INSERT INTO _driver_status (id, new_status)
SELECT d.id,
  CASE WHEN MAX(CASE WHEN t.status = '作业中' THEN 1 ELSE 0 END) = 1 THEN '作业中'
       WHEN MAX(CASE WHEN t.status = '已派单' THEN 1 ELSE 0 END) = 1 THEN '已派单'
       ELSE '可派单' END
FROM drivers d
LEFT JOIN farm_tasks t ON t.assigned_driver_id = d.id AND t.status IN ('作业中','已派单')
GROUP BY d.id;

UPDATE drivers d
JOIN _driver_status x ON x.id = d.id
SET d.status = CASE WHEN d.status = '休息' THEN d.status ELSE x.new_status END;
