CREATE TABLE IF NOT EXISTS machines (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(40) NOT NULL UNIQUE,
  name VARCHAR(120) NOT NULL,
  model VARCHAR(80) NOT NULL,
  horsepower INT NOT NULL,
  field_name VARCHAR(120) NOT NULL DEFAULT '',
  status VARCHAR(40) NOT NULL DEFAULT '空闲',
  qr_code VARCHAR(120) NOT NULL DEFAULT '',
  work_hours DECIMAL(10,2) NOT NULL DEFAULT 0,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS drivers (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(80) NOT NULL,
  license_no VARCHAR(80) NOT NULL,
  phone VARCHAR(40) NOT NULL,
  shift_name VARCHAR(40) NOT NULL DEFAULT '早班',
  rest_day VARCHAR(40) NOT NULL DEFAULT '周日',
  rating DECIMAL(3,2) NOT NULL DEFAULT 5.0,
  month_area_mu DECIMAL(10,2) NOT NULL DEFAULT 0,
  status VARCHAR(40) NOT NULL DEFAULT '空闲'
);

CREATE TABLE IF NOT EXISTS farm_tasks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_type VARCHAR(40) NOT NULL,
  field_name VARCHAR(120) NOT NULL,
  area_mu DECIMAL(10,2) NOT NULL,
  estimated_hours DECIMAL(10,2) NOT NULL,
  status VARCHAR(40) NOT NULL DEFAULT '待派单',
  priority VARCHAR(20) NOT NULL DEFAULT '中',
  machine_code VARCHAR(40) DEFAULT NULL,
  driver_name VARCHAR(80) DEFAULT NULL,
  planned_start DATETIME DEFAULT NULL,
  planned_end DATETIME DEFAULT NULL,
  idempotency_key VARCHAR(128) DEFAULT NULL UNIQUE,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_task_status (status),
  INDEX idx_task_machine (machine_code),
  INDEX idx_task_driver (driver_name),
  INDEX idx_task_window (planned_start, planned_end),
  INDEX idx_task_idem (idempotency_key)
);

CREATE TABLE IF NOT EXISTS dispatch_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  action VARCHAR(40) NOT NULL,
  from_status VARCHAR(40) DEFAULT NULL,
  to_status VARCHAR(40) NOT NULL,
  machine_code VARCHAR(40) DEFAULT NULL,
  driver_name VARCHAR(80) DEFAULT NULL,
  operator VARCHAR(80) DEFAULT '系统',
  remark VARCHAR(500) DEFAULT NULL,
  idempotency_key VARCHAR(128) DEFAULT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_hist_task (task_id),
  INDEX idx_hist_action (action),
  INDEX idx_hist_idem (idempotency_key)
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
  fuel_cost DECIMAL(10,2) NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS maintenance_reminders (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  machine_code VARCHAR(40) NOT NULL,
  title VARCHAR(160) NOT NULL,
  due_date DATE NOT NULL,
  remaining_hours INT NOT NULL,
  level_name VARCHAR(40) NOT NULL,
  last_service_record VARCHAR(200) DEFAULT ''
);

INSERT INTO machines(code, name, model, horsepower, field_name, status, qr_code, work_hours) VALUES
('NJ-2026-001', '东方红 1804', 'LX1804', 180, '北岭 1 号田', '作业中', 'QR-NJ-001', 284.5),
('NJ-2026-002', '雷沃谷神收割机', 'GE80S', 160, '南湾稻田', '空闲', 'QR-NJ-002', 412.0),
('NJ-2026-003', '中联履带拖拉机', 'RK140', 140, '西坡旱地', '维修中', 'QR-NJ-003', 98.0),
('NJ-2026-004', '约翰迪尔 6E', '6E-1504', 150, '东河麦田', '空闲', 'QR-NJ-004', 356.0);

INSERT INTO drivers(name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status) VALUES
('周明', 'A2-4101811990', '13800010001', '早班', '周日', 4.8, 486.0, '作业中'),
('何燕', 'B2-4101811992', '13800010002', '中班', '周三', 4.7, 318.0, '空闲'),
('刘强', 'A1-4101811988', '13800010003', '夜班', '周五', 4.6, 402.0, '空闲');

INSERT INTO farm_tasks(task_type, field_name, area_mu, estimated_hours, status, priority, machine_code, driver_name, planned_start, planned_end) VALUES
('耕地', '北岭 1 号田', 180.0, 9.5, '已派单', '高', 'NJ-2026-001', '周明', '2026-07-24 08:00:00', '2026-07-24 18:00:00'),
('播种', '西坡旱地', 96.0, 6.0, '待派单', '中', NULL, NULL, NULL, NULL),
('施肥', '南湾稻田', 132.0, 5.5, '待派单', '中', NULL, NULL, NULL, NULL),
('收割', '东河麦田', 210.0, 11.0, '已完成', '高', 'NJ-2026-004', '刘强', '2026-07-23 06:30:00', '2026-07-23 17:30:00');

INSERT INTO work_records(machine_code, driver_name, work_date, task_type, actual_hours, fuel_liters, area_mu, fuel_cost) VALUES
('NJ-2026-001', '周明', '2026-05-31', '耕地', 8.5, 76, 156, 562.4),
('NJ-2026-002', '何燕', '2026-05-30', '播种', 5.8, 43, 88, 318.2),
('NJ-2026-004', '刘强', '2026-05-29', '收割', 10.2, 91, 203, 673.4),
('NJ-2026-001', '周明', '2026-05-28', '施肥', 6.4, 55, 122, 407.0);

INSERT INTO maintenance_reminders(machine_code, title, due_date, remaining_hours, level_name, last_service_record) VALUES
('NJ-2026-001', '100 小时换机油', '2026-06-05', 16, 'warning', '2026-04-28 已更换滤芯'),
('NJ-2026-003', '液压系统复检', '2026-06-02', 0, 'danger', '2026-05-25 漏油维修'),
('NJ-2026-002', '刀盘检查', '2026-06-12', 42, 'normal', '2026-05-12 例行保养');
