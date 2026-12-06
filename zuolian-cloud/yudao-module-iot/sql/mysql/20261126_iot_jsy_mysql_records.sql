-- [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
-- 及时优（JSY）回调数据 MySQL 存储（2026-11-26 用户定案：**不入 TDengine，MySQL 为唯一业务存储**——事件型低频数据，非实时连续上报）
-- 设计依据：及时优接口设计.md §6.3 第 7 步（用户定案改存 MySQL）；Q7 隐私红线：mobile/userName 不入库
-- MySQL 5.7 兼容（IOT-15）；仅执行一次；unique key 防「回调+补偿」双通道重复
-- 说明：列名与物模型标识符对应（duration→train_duration、state→train_state，TDengine 保留字改名同因）

CREATE TABLE IF NOT EXISTS iot_jsy_training_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  connection_id BIGINT NOT NULL COMMENT 'iot_third_party_connection.id',
  device_id BIGINT NOT NULL COMMENT 'iot_device.id',
  device_sn VARCHAR(64) NOT NULL,
  event_id VARCHAR(64) NOT NULL COMMENT '回调 eventId / 补偿 inc-{recordId}',
  record_id VARCHAR(32) NULL COMMENT '供应商记录ID（超长时为空，靠 Redis 幂等兜底）',
  upload_method TINYINT NULL COMMENT '1=WiFi直连 2=蓝牙代理',
  pressure DOUBLE NULL,
  train_duration DOUBLE NULL COMMENT '训练时长(分钟)',
  mode VARCHAR(64) NULL,
  program VARCHAR(64) NULL,
  train_state VARCHAR(16) NULL COMMENT 'OK/STOP/EE1/EE2（v1.1 后枚举待对方确认）',
  start_time VARCHAR(32) NULL,
  end_time VARCHAR(32) NULL,
  occurred_time VARCHAR(32) NULL COMMENT '事件发生时间(字符串, GMT+8)',
  source_timestamp BIGINT NULL COMMENT '事件发生时间(毫秒)',
  receive_time DATETIME NOT NULL COMMENT '我方接收时间',
  creator VARCHAR(64) DEFAULT '',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT '',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT NOT NULL DEFAULT b'0',
  UNIQUE KEY uk_record (record_id),
  KEY idx_device_receive (device_id, receive_time),
  KEY idx_tenant (tenant_id)
) COMMENT '及时优训练记录（MySQL 唯一业务存储，2026-11-26 定案：不入 TD）';

CREATE TABLE IF NOT EXISTS iot_jsy_bphr_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  connection_id BIGINT NOT NULL COMMENT 'iot_third_party_connection.id',
  device_id BIGINT NOT NULL COMMENT 'iot_device.id',
  device_sn VARCHAR(64) NOT NULL,
  event_id VARCHAR(64) NOT NULL,
  record_id VARCHAR(32) NULL,
  upload_method TINYINT NULL,
  sbp_left INT NULL COMMENT '左臂收缩压 mmHg',
  dbp_left INT NULL,
  sbp_right INT NULL,
  dbp_right INT NULL,
  heart_rate INT NULL COMMENT '心率 bpm',
  measure_time VARCHAR(32) NULL,
  occurred_time VARCHAR(32) NULL,
  source_timestamp BIGINT NULL,
  receive_time DATETIME NOT NULL,
  creator VARCHAR(64) DEFAULT '',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT '',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT NOT NULL DEFAULT b'0',
  UNIQUE KEY uk_record (record_id),
  KEY idx_device_receive (device_id, receive_time),
  KEY idx_tenant (tenant_id)
) COMMENT '及时优血压心率记录（MySQL 唯一业务存储，2026-11-26 定案：不入 TD）';
