-- ============================================================
-- 数据库演进脚本: 从演示式派单升级为完整调度闭环
-- 目标版本: v2 - 完整调度闭环
-- 适用: 已经执行过 v1 (init.sql 旧版) 的数据库
-- 说明: 本脚本为幂等演进，可重复执行；不引入新的技术栈依赖。
-- ============================================================

-- 1. machines 表增补字段 (旧表无 purchased_at / photo_url / current_task / updated_at)
ALTER TABLE machines
  ADD COLUMN IF NOT EXISTS purchased_at DATE NULL AFTER qr_code,
  ADD COLUMN IF NOT EXISTS photo_url VARCHAR(255) NULL AFTER purchased_at,
  ADD COLUMN IF NOT EXISTS current_task VARCHAR(160) NULL AFTER work_hours,
  ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP;

-- 2. drivers 表增补字段
ALTER TABLE drivers
  ADD COLUMN IF NOT EXISTS rating DECIMAL(3,2) NOT NULL DEFAULT 5.00 AFTER rest_day,
  ADD COLUMN IF NOT EXISTS month_area_mu DECIMAL(10,2) NOT NULL DEFAULT 0 AFTER rating,
  ADD COLUMN IF NOT EXISTS status VARCHAR(40) NOT NULL DEFAULT '可派单' AFTER month_area_mu,
  ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP;

-- 3. farm_tasks 表演进 (保留旧数据，新增字段)
ALTER TABLE farm_tasks
  CHANGE COLUMN id id BIGINT PRIMARY KEY AUTO_INCREMENT,
  ADD COLUMN IF NOT EXISTS task_no VARCHAR(40) NULL AFTER id,
  CHANGE COLUMN task_type task_type VARCHAR(40) NOT NULL,
  CHANGE COLUMN field_name field_name VARCHAR(120) NOT NULL,
  CHANGE COLUMN area_mu area_mu DECIMAL(10,2) NOT NULL,
  CHANGE COLUMN estimated_hours estimated_hours DECIMAL(10,2) NOT NULL,
  CHANGE COLUMN status status VARCHAR(40) NOT NULL DEFAULT '待派单',
  ADD COLUMN IF NOT EXISTS priority VARCHAR(20) NOT NULL DEFAULT '中' AFTER status,
  ADD COLUMN IF NOT EXISTS planned_start_at DATETIME NULL AFTER priority,
  ADD COLUMN IF NOT EXISTS planned_end_at DATETIME NULL AFTER planned_start_at,
  ADD COLUMN IF NOT EXISTS assigned_machine_code VARCHAR(40) NULL AFTER planned_end_at,
  ADD COLUMN IF NOT EXISTS assigned_driver_id BIGINT NULL AFTER assigned_machine_code,
  ADD COLUMN IF NOT EXISTS actual_start_at DATETIME NULL AFTER assigned_driver_id,
  ADD COLUMN IF NOT EXISTS actual_end_at DATETIME NULL AFTER actual_start_at,
  ADD COLUMN IF NOT EXISTS actual_hours DECIMAL(10,2) NULL AFTER actual_end_at,
  ADD COLUMN IF NOT EXISTS actual_area_mu DECIMAL(10,2) NULL AFTER actual_hours,
  ADD COLUMN IF NOT EXISTS notes VARCHAR(500) NULL AFTER actual_area_mu,
  ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(80) NULL AFTER notes,
  ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 0 AFTER idempotency_key,
  ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  ADD UNIQUE KEY IF NOT EXISTS uniq_task_no (task_no),
  ADD UNIQUE KEY IF NOT EXISTS uniq_task_idempotency (idempotency_key),
  ADD KEY IF NOT EXISTS idx_task_status_window (status, planned_start_at, planned_end_at),
  ADD KEY IF NOT EXISTS idx_task_machine_window (assigned_machine_code, status, planned_start_at, planned_end_at),
  ADD KEY IF NOT EXISTS idx_task_driver_window (assigned_driver_id, status, planned_start_at, planned_end_at);

-- 旧推荐字段在升级后由 assigned_machine_code / assigned_driver_id 取代，保留以兼容旧代码
-- ALTER TABLE farm_tasks DROP COLUMN recommended_machine, DROP COLUMN recommended_driver;

-- 4. 新建调度历史表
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
  KEY idx_history_task (task_id, created_at),
  UNIQUE KEY uniq_history_idempotency (idempotency_key),
  CONSTRAINT fk_history_task FOREIGN KEY (task_id) REFERENCES farm_tasks(id)
);

-- 5. work_records 增补 fuel_cost 字段
ALTER TABLE work_records
  ADD COLUMN IF NOT EXISTS fuel_cost DECIMAL(10,2) NOT NULL DEFAULT 0 AFTER area_mu,
  ADD KEY IF NOT EXISTS idx_record_date (work_date);

-- 6. 新建轨迹点表 (v1 无此表)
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

-- 7. 新建看板模块项表
CREATE TABLE IF NOT EXISTS dashboard_items (
  id VARCHAR(40) PRIMARY KEY,
  title VARCHAR(120) NOT NULL,
  description VARCHAR(255) NOT NULL,
  status VARCHAR(40) NOT NULL,
  score INT NOT NULL
);

-- 8. 为旧任务补齐 task_no / 时间窗 (若为空)
UPDATE farm_tasks
   SET task_no = CONCAT('T', id)
 WHERE task_no IS NULL OR task_no = '';

-- 9. 统一任务状态到五态
UPDATE farm_tasks SET status = '待派单' WHERE status NOT IN ('待派单','已派单','作业中','已完成','已取消');

-- 10. 为已有派单任务补齐历史记录
INSERT INTO task_dispatch_history(task_id, action, from_status, to_status, machine_code, driver_id, reason, operator)
SELECT id, 'CREATE', NULL, '待派单', NULL, NULL, '升级补录', '系统'
  FROM farm_tasks
 WHERE id NOT IN (SELECT task_id FROM task_dispatch_history);
