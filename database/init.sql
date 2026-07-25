-- ============================================================
-- 农机调度管理系统 - 数据库结构
-- 统一任务状态: 待派单 / 已派单 / 作业中 / 已完成 / 已取消
-- 面积单位: 亩   工时单位: 小时
-- 同一资源时间窗不得重叠 (由应用层 + 索引共同保证)
-- ============================================================

CREATE TABLE IF NOT EXISTS machines (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(40) NOT NULL UNIQUE,
  name VARCHAR(120) NOT NULL,
  model VARCHAR(80) NOT NULL,
  horsepower INT NOT NULL,
  field_name VARCHAR(120) NOT NULL,
  status VARCHAR(40) NOT NULL DEFAULT '空闲',
  qr_code VARCHAR(120) NOT NULL,
  work_hours DECIMAL(10,2) NOT NULL DEFAULT 0,
  purchased_at DATE,
  photo_url VARCHAR(255),
  current_task VARCHAR(160),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS drivers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(80) NOT NULL,
  license_no VARCHAR(80) NOT NULL,
  phone VARCHAR(40) NOT NULL,
  shift_name VARCHAR(40) NOT NULL,
  rest_day VARCHAR(40) NOT NULL,
  rating DECIMAL(3,2) NOT NULL DEFAULT 5.00,
  month_area_mu DECIMAL(10,2) NOT NULL DEFAULT 0,
  status VARCHAR(40) NOT NULL DEFAULT '可派单',
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS farm_tasks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_no VARCHAR(40) NOT NULL UNIQUE,
  task_type VARCHAR(40) NOT NULL,
  field_name VARCHAR(120) NOT NULL,
  area_mu DECIMAL(10,2) NOT NULL,
  estimated_hours DECIMAL(10,2) NOT NULL,
  status VARCHAR(40) NOT NULL DEFAULT '待派单',
  priority VARCHAR(20) NOT NULL DEFAULT '中',
  planned_start_at DATETIME NOT NULL,
  planned_end_at DATETIME NOT NULL,
  assigned_machine_code VARCHAR(40),
  assigned_driver_id BIGINT,
  actual_start_at DATETIME,
  actual_end_at DATETIME,
  actual_hours DECIMAL(10,2),
  actual_area_mu DECIMAL(10,2),
  notes VARCHAR(500),
  idempotency_key VARCHAR(80),
  version INT NOT NULL DEFAULT 0,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uniq_task_idempotency (idempotency_key),
  KEY idx_task_status_window (status, planned_start_at, planned_end_at),
  KEY idx_task_machine_window (assigned_machine_code, status, planned_start_at, planned_end_at),
  KEY idx_task_driver_window (assigned_driver_id, status, planned_start_at, planned_end_at),
  CONSTRAINT fk_task_machine FOREIGN KEY (assigned_machine_code) REFERENCES machines(code),
  CONSTRAINT fk_task_driver FOREIGN KEY (assigned_driver_id) REFERENCES drivers(id),
  CONSTRAINT chk_task_window CHECK (planned_end_at > planned_start_at),
  CONSTRAINT chk_task_area CHECK (area_mu > 0),
  CONSTRAINT chk_task_hours CHECK (estimated_hours > 0)
);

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

CREATE TABLE IF NOT EXISTS work_records (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  machine_code VARCHAR(40) NOT NULL,
  driver_name VARCHAR(80) NOT NULL,
  work_date DATE NOT NULL,
  task_type VARCHAR(40) NOT NULL,
  actual_hours DECIMAL(10,2) NOT NULL,
  fuel_liters DECIMAL(10,2) NOT NULL,
  area_mu DECIMAL(10,2) NOT NULL,
  fuel_cost DECIMAL(10,2) NOT NULL DEFAULT 0,
  KEY idx_record_date (work_date)
);

CREATE TABLE IF NOT EXISTS maintenance_reminders (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  machine_code VARCHAR(40) NOT NULL,
  title VARCHAR(160) NOT NULL,
  due_date DATE NOT NULL,
  remaining_hours INT NOT NULL,
  level_name VARCHAR(40) NOT NULL,
  last_service_record VARCHAR(255)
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

-- ============================================================
-- 种子数据
-- ============================================================
INSERT INTO machines(code, name, model, horsepower, field_name, status, qr_code, work_hours, purchased_at, photo_url) VALUES
('NJ-2026-001', '东方红 1804', 'LX1804', 180, '北岭 1 号田', '作业中', 'QR-NJ-001', 284.50, '2023-03-12', '/assets/machine-tractor.jpg'),
('NJ-2026-002', '雷沃谷神收割机', 'GE80S', 160, '南湾稻田', '空闲', 'QR-NJ-002', 412.00, '2022-09-18', '/assets/machine-harvester.jpg'),
('NJ-2026-003', '中联履带拖拉机', 'RK140', 140, '西坡旱地', '维修中', 'QR-NJ-003', 98.00, '2024-01-06', '/assets/machine-crawler.jpg'),
('NJ-2026-004', '约翰迪尔 6E1404', '6E1404', 140, '东河麦田', '空闲', 'QR-NJ-004', 520.00, '2021-06-20', '/assets/machine-tractor.jpg');

INSERT INTO drivers(name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status) VALUES
('周明', 'A2-4101811990', '13800010001', '早班', '周日', 4.80, 486.0, '作业中'),
('何燕', 'B2-4101811992', '13800010002', '中班', '周三', 4.70, 318.0, '可派单'),
('刘强', 'A1-4101811988', '13800010003', '夜班', '周五', 4.60, 402.0, '可派单');

-- 任务示例 (时间窗使用动态时间，避免过期)
INSERT INTO farm_tasks
(task_no, task_type, field_name, area_mu, estimated_hours, status, priority, planned_start_at, planned_end_at, assigned_machine_code, assigned_driver_id, actual_start_at, notes, version)
VALUES
('T20260724001', '耕地', '北岭 1 号田', 180.00, 9.50, '作业中', '高',
 CONCAT(CURDATE(), ' 08:00:00'), CONCAT(CURDATE(), ' 18:00:00'),
 'NJ-2026-001', 1, CONCAT(CURDATE(), ' 08:05:00'), '春耕翻地，地块较硬', 0),
('T20260724002', '播种', '西坡旱地', 96.00, 6.00, '待派单', '中',
 CONCAT(CURDATE(), ' 07:30:00'), CONCAT(CURDATE(), ' 14:00:00'),
 NULL, NULL, NULL, NULL, 0),
('T20260724003', '施肥', '南湾稻田', 132.00, 5.50, '待派单', '中',
 CONCAT(CURDATE(), ' 14:00:00'), CONCAT(CURDATE(), ' 20:00:00'),
 NULL, NULL, NULL, NULL, 0),
('T20260724004', '收割', '东河麦田', 210.00, 11.00, '已完成', '高',
 DATE_SUB(CURDATE(), INTERVAL 1 DAY) + INTERVAL 6 HOUR, DATE_SUB(CURDATE(), INTERVAL 1 DAY) + INTERVAL 17 HOUR,
 'NJ-2026-004', 3, DATE_SUB(CURDATE(), INTERVAL 1 DAY) + INTERVAL 6 HOUR + INTERVAL 30 MINUTE, '麦收完成', 0),
('T20260724005', '植保', '南湾稻田', 80.00, 4.00, '已派单', '低',
 CONCAT(CURDATE(), ' 13:00:00'), CONCAT(CURDATE(), ' 17:00:00'),
 'NJ-2026-002', 2, NULL, '已安排下午植保', 0);

UPDATE machines SET current_task = '耕地·北岭 1 号田' WHERE code = 'NJ-2026-001';
UPDATE machines SET current_task = '植保·南湾稻田', status = '作业中' WHERE code = 'NJ-2026-002';
UPDATE machines SET status = '维修中' WHERE code = 'NJ-2026-003';
UPDATE machines SET status = '空闲', current_task = NULL WHERE code = 'NJ-2026-004';
UPDATE drivers SET status = '作业中' WHERE id = 1;
UPDATE drivers SET status = '作业中' WHERE id = 2;
UPDATE drivers SET status = '可派单' WHERE id = 3;
UPDATE farm_tasks SET actual_end_at = DATE_SUB(CURDATE(), INTERVAL 1 DAY) + INTERVAL 17 HOUR,
                      actual_hours = 10.5, actual_area_mu = 210.0
WHERE task_no = 'T20260724004';

INSERT INTO maintenance_reminders(machine_code, title, due_date, remaining_hours, level_name, last_service_record) VALUES
('NJ-2026-001', '100 小时换机油', DATE_ADD(CURDATE(), INTERVAL 5 DAY), 16, 'warning', '2026-04-28 已更换滤芯'),
('NJ-2026-003', '液压系统复检', DATE_SUB(CURDATE(), INTERVAL 1 DAY), 0, 'danger', '2026-05-25 漏油维修'),
('NJ-2026-002', '刀盘检查', DATE_ADD(CURDATE(), INTERVAL 12 DAY), 42, 'normal', '2026-05-12 例行保养');

INSERT INTO work_records(machine_code, driver_name, work_date, task_type, actual_hours, fuel_liters, area_mu, fuel_cost) VALUES
('NJ-2026-001', '周明', DATE_SUB(CURDATE(), INTERVAL 6 DAY), '耕地', 8.5, 76.0, 156.0, 562.40),
('NJ-2026-002', '何燕', DATE_SUB(CURDATE(), INTERVAL 5 DAY), '播种', 5.8, 43.0, 88.0, 318.20),
('NJ-2026-004', '刘强', DATE_SUB(CURDATE(), INTERVAL 4 DAY), '收割', 10.2, 91.0, 203.0, 673.40),
('NJ-2026-001', '周明', DATE_SUB(CURDATE(), INTERVAL 3 DAY), '施肥', 6.4, 55.0, 122.0, 407.00),
('NJ-2026-002', '何燕', DATE_SUB(CURDATE(), INTERVAL 2 DAY), '植保', 4.0, 30.0, 78.0, 222.00),
('NJ-2026-001', '周明', DATE_SUB(CURDATE(), INTERVAL 1 DAY), '耕地', 9.0, 80.0, 170.0, 592.00),
('NJ-2026-004', '刘强', DATE_SUB(CURDATE(), INTERVAL 1 DAY), '收割', 10.5, 93.0, 210.0, 688.20);

INSERT INTO track_points(machine_code, task_type, captured_at, longitude, latitude, speed, field_boundary) VALUES
('NJ-2026-001', '耕地', DATE_FORMAT(NOW(), '%Y-%m-%d 08:10'), 116.316, 39.985, 8.2, '北岭 1 号田'),
('NJ-2026-001', '耕地', DATE_FORMAT(NOW(), '%Y-%m-%d 09:20'), 116.322, 39.988, 7.6, '北岭 1 号田'),
('NJ-2026-001', '耕地', DATE_FORMAT(NOW(), '%Y-%m-%d 10:30'), 116.329, 39.991, 8.8, '北岭 1 号田'),
('NJ-2026-002', '播种', DATE_FORMAT(DATE_SUB(NOW(), INTERVAL 1 DAY), '%Y-%m-%d 15:00'), 116.301, 39.972, 6.4, '西坡旱地');

INSERT INTO dashboard_items(id, title, description, status, score) VALUES
('module-1', '农机档案', '唯一编号、二维码、照片和状态筛选', '运行中', 92),
('module-2', '任务调度', '推荐空闲农机和驾驶员并支持派单/改派/取消', '运行中', 96),
('module-3', '轨迹地图', '实时位置、历史轨迹和地块边界', '运行中', 88),
('module-4', '作业统计', '日报、月报、油耗成本和面积统计', '运行中', 91),
('module-5', '保养提醒', '按工时和日历周期生成预警', '运行中', 87),
('module-6', '驾驶员', '证照、排班、评价和历史作业量', '运行中', 89),
('module-7', '调度看板', '待办、空闲、作业中和七日趋势', '运行中', 95);

-- 为已完成任务补充历史
INSERT INTO task_dispatch_history(task_id, action, from_status, to_status, machine_code, driver_id, driver_name, reason, operator, created_at)
SELECT id, 'CREATE', NULL, '待派单', NULL, NULL, NULL, '建单', '系统', created_at FROM farm_tasks;
INSERT INTO task_dispatch_history(task_id, action, from_status, to_status, machine_code, driver_id, driver_name, reason, operator, created_at)
SELECT id, 'DISPATCH', '待派单', '已派单', assigned_machine_code, assigned_driver_id, '周明', '派单', '调度员', created_at + INTERVAL 5 MINUTE
FROM farm_tasks WHERE assigned_machine_code IS NOT NULL;
INSERT INTO task_dispatch_history(task_id, action, from_status, to_status, machine_code, driver_id, driver_name, reason, operator, created_at)
SELECT id, 'START', '已派单', '作业中', assigned_machine_code, assigned_driver_id, '周明', '开始作业', '驾驶员', actual_start_at
FROM farm_tasks WHERE actual_start_at IS NOT NULL;
INSERT INTO task_dispatch_history(task_id, action, from_status, to_status, machine_code, driver_id, driver_name, reason, operator, created_at)
SELECT id, 'COMPLETE', '作业中', '已完成', assigned_machine_code, assigned_driver_id, '刘强', '完工', '调度员', actual_end_at
FROM farm_tasks WHERE status = '已完成' AND actual_end_at IS NOT NULL;
