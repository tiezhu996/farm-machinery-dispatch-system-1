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
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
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
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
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
  planned_start_at TIMESTAMP NOT NULL,
  planned_end_at TIMESTAMP NOT NULL,
  assigned_machine_code VARCHAR(40),
  assigned_driver_id BIGINT,
  actual_start_at TIMESTAMP,
  actual_end_at TIMESTAMP,
  actual_hours DECIMAL(10,2),
  actual_area_mu DECIMAL(10,2),
  notes VARCHAR(500),
  idempotency_key VARCHAR(80),
  version INT NOT NULL DEFAULT 0,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_task_status_window ON farm_tasks (status, planned_start_at, planned_end_at);
CREATE INDEX IF NOT EXISTS idx_task_machine_window ON farm_tasks (assigned_machine_code, status, planned_start_at, planned_end_at);
CREATE INDEX IF NOT EXISTS idx_task_driver_window ON farm_tasks (assigned_driver_id, status, planned_start_at, planned_end_at);
CREATE UNIQUE INDEX IF NOT EXISTS uniq_task_idempotency ON farm_tasks (idempotency_key);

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
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_history_task ON task_dispatch_history (task_id, created_at);
CREATE UNIQUE INDEX IF NOT EXISTS uniq_history_idem_action ON task_dispatch_history (task_id, action, idempotency_key);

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

CREATE TABLE IF NOT EXISTS schema_migrations (
  version VARCHAR(40) PRIMARY KEY,
  applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  success TINYINT NOT NULL DEFAULT 1
);
