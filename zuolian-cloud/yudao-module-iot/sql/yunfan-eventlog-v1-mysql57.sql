-- =====================================================================
-- 云帆 FDV6-W 动作事件日志（iot_yunfan_event_log）+ 事件查询按钮权限
-- 版本：yunfan-eventlog-v1（MySQL 5.7 兼容；幂等，可重复执行）
-- 依赖：yunfan-v1-mysql57.sql（云帆菜单/产品分类/协议字典）
-- 背景：采集器收到告警类事件跳变（fallStatus/askForHelp/residentStatus 0→1）
--       时写一行，供联调验证全链路 + 事件审计；不替代 guard_fall_alert（告警业务表）。
-- [IOT-DEPLOY] modes=integrated,standalone; owner=iot-server
-- =====================================================================

-- ------------------------------------------------------------------
-- 表：云帆设备动作事件日志（纯新增，IoT 自有表 IOT-03；写入口 YunfanEventLogService）
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS iot_yunfan_event_log (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL COMMENT 'iot_device.id',
 imei varchar(64) NOT NULL COMMENT '设备标识(external_device_id,topic MAC段)',
 event_id varchar(64) NOT NULL COMMENT '事件UUID(幂等键,采集器生成)',
 event_type varchar(16) NOT NULL COMMENT '动作类型:FALL(跌倒)/HELP(呼救)/RESIDENT(静止驻留)',
 event_key varchar(32) NOT NULL COMMENT '触发属性名:fallStatus/askForHelp/residentStatus',
 event_value varchar(8) NOT NULL COMMENT '触发值(当前值)',
 prev_value varchar(8) DEFAULT NULL COMMENT '跳变前值(NULL=首次上报无前值)',
 params varchar(2048) DEFAULT NULL COMMENT '触发报文params原文(JSON)',
 received_at datetime NOT NULL COMMENT '采集器接收时间',
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 UNIQUE KEY uk_yunfan_evt_event_id (event_id),
 KEY idx_yunfan_evt_device (device_id, create_time),
 KEY idx_yunfan_evt_type (event_type, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='云帆设备动作事件日志';

-- ------------------------------------------------------------------
-- 按钮：云帆事件查询（维护页「事件日志」页签数据接口 iot:yunfan-event-log/page）
-- 挂在云帆设备菜单下（yunfan-v1 已建），按 permission 幂等
-- ------------------------------------------------------------------
SET @yunfan_evt_menu = (SELECT id FROM system_menu WHERE permission = 'iot:yunfan-device:query' AND deleted = 0 LIMIT 1);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆事件查询', 'iot:yunfan-event-log:query', 3, 7, @yunfan_evt_menu, '', 0, '1', '1'
WHERE @yunfan_evt_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-event-log:query' AND deleted = 0);
