INSERT INTO machines (code, name, model, horsepower, field_name, status, qr_code, work_hours)
VALUES ('NJ-001', '东方红 1804', 'LX1804', 180, '北岭 1 号田', '空闲', 'QR-001', 100.0);
INSERT INTO machines (code, name, model, horsepower, field_name, status, qr_code, work_hours)
VALUES ('NJ-002', '雷沃谷神收割机', 'GE80S', 160, '南湾稻田', '空闲', 'QR-002', 200.0);
INSERT INTO machines (code, name, model, horsepower, field_name, status, qr_code, work_hours)
VALUES ('NJ-003', '中联履带拖拉机', 'RK140', 140, '西坡旱地', '维修中', 'QR-003', 50.0);

INSERT INTO drivers (name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status)
VALUES ('周明', 'A2-001', '1380001', '早班', '周日', 4.8, 100.0, '可派单');
INSERT INTO drivers (name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status)
VALUES ('何燕', 'B2-002', '1380002', '中班', '周三', 4.7, 200.0, '可派单');
INSERT INTO drivers (name, license_no, phone, shift_name, rest_day, rating, month_area_mu, status)
VALUES ('刘强', 'A1-003', '1380003', '夜班', '周五', 4.6, 150.0, '休息');
