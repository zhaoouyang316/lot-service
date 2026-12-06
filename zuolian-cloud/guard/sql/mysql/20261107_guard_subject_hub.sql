-- 2026-11-07 后台会员守护·创建守护对象并绑定老人主控设备ID（10_设计 §4.1，入口=会员详情页·会员守护区块）
-- 变更：guard_device_subject 加 hub_device_id 列。守护↔主控一对一：创建守护对象时录入主控设备ID，
-- 经 IoT API 校验存在后落库；后续「按守护对象查设备分页」用该列调 IoT 按主控查询（iot_device.hub_device_id 已存在，无需变更）。
-- 本脚本不含任何凭据；幂等可整体重复执行（与 20261104_guard_device_app.sql 尾部列升级同模式）。
-- 执行方式：mysql --default-character-set=utf8mb4 < 本文件（或客户端内 source 本文件），需已 USE 目标库。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='hub_device_id')=0,
  'ALTER TABLE guard_device_subject ADD COLUMN hub_device_id BIGINT NULL COMMENT ''守护主控设备ID（创建守护对象时录入并经IoT校验，守护↔主控一对一；NULL=未设置）'' AFTER owner_member_id',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 执行后验证：应返回 hub_device_id 一行且 COMMENT 为上述中文。
SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_COMMENT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='hub_device_id';
