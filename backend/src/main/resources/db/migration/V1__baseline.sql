-- ============================================================
-- V1: Baseline schema for fresh installs
-- Idempotent: safe to run on empty DB. For existing DBs,
-- CREATE TABLE IF NOT EXISTS / INSERT IGNORE make it a no-op.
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
  KEY idx_task_status_window (status, planned_start_at, planned_end_at),
  KEY idx_task_machine_window (assigned_machine_code, status, planned_start_at, planned_end_at),
  KEY idx_task_driver_window (assigned_driver_id, status, planned_start_at, planned_end_at)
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
  KEY idx_history_task (task_id, created_at)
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

-- Seed catalog data (machines & drivers). Status starts as 空闲/可派单;
-- V2 reconciles resource status from actual task assignments.
INSERT IGNORE INTO machines(code, name, model, horsepower, field_name, status, qr_code, work_hours, purchased_at, photo_url) VALUES
('NJ-2026-001', '东方红 1804', 'LX1804', 180, '北岭 1 号田', '空闲', 'QR-NJ-001', 284.50, '2023-03-12', '/assets/machine-tractor.jpg'),
('NJ-2026-002', '雷沃谷神收割机', 'GE80S', 160, '南湾稻田', '空闲', 'QR-NJ-002', 412.00, '2022-09-18', '/assets/machine-harvester.jpg'),
('NJ-2026-003', '中联履带拖拉机', 'RK140', 140, '西坡旱地', '维修中', 'QR-NJ-003', 98.00, '2024-01-06', '/assets/machine-crawler.jpg'),
('NJ-2026-004', '约翰迪尔 6E1404', '6E1404', 140, '东河麦田', '空闲', 'QR-NJ-004', 520.00, '2021-06-20', '/assets/machine-tractor.jpg');

INSERT IGNORE INTO drivers(name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status) VALUES
('周明', 'A2-4101811990', '13800010001', '早班', '周日', 4.80, 486.0, '可派单'),
('何燕', 'B2-4101811992', '13800010002', '中班', '周三', 4.70, 318.0, '可派单'),
('刘强', 'A1-4101811988', '13800010003', '夜班', '周五', 4.60, 402.0, '休息');
