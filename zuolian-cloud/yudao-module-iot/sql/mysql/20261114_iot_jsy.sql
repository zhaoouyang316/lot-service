-- [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
-- 及时优（JSY）设备对接 P1 增量脚本（MySQL 5.7 兼容，IOT-15）
-- 设计依据：及时优接口设计.md §7（2026-11-13 对齐稿 v0.2）
-- 说明：baseUrl 复用 brokerUri 列（语义映射，jsy 分支校验 http/https），不新增 base_url 列。
-- 本脚本仅执行一次；重复执行 ALTER 会报列已存在（MySQL 5.7 无 ADD COLUMN IF NOT EXISTS）。

-- 1) 连接表扩展：回调验签密钥（加密）+ 订阅 ID（P2 订阅同步使用）
ALTER TABLE iot_third_party_connection
  ADD COLUMN callback_secret_encrypted VARCHAR(512) NULL COMMENT '及时优回调验签密钥(加密)',
  ADD COLUMN subscription_id BIGINT NULL COMMENT '及时优订阅ID(P2使用)';

-- 2) scope 映射表（纯新增，P2 订阅同步使用；P1 先建表不影响）
CREATE TABLE IF NOT EXISTS iot_jsy_scope (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  device_id BIGINT NOT NULL COMMENT 'iot_device.id',
  connection_id BIGINT NOT NULL,
  scope_id BIGINT NOT NULL COMMENT '及时优 scope id',
  event_type VARCHAR(16) NOT NULL COMMENT 'TRAINING/BP_HR',
  creator VARCHAR(64) DEFAULT '',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT '',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT NOT NULL DEFAULT b'0',
  UNIQUE KEY uk_device_event (device_id, event_type, deleted)
) COMMENT '及时优订阅scope映射';