-- ------------------------------------------------------------------
-- 云帆瑞达 FDV6-W 人体跌倒探测器对接 V1：命令日志表 + 分类 + 字典 + 菜单（MySQL 5.7；幂等，可重复执行）
-- [IOT-DEPLOY] modes=integrated,standalone; owner=iot-server
-- 设计：云帆 FDV6-W 协议 V1.3（02 属性/协议、03 命令、05 §4.1 表规格）
-- 设备主档复用 iot_device：device_type=0（直连设备，私有 MQTT 直连 EMQX）、external_device_id=IMEI
-- 云帆产品：设备类型选「直连设备」、协议类型选「云帆瑞达」（yunfan；非 mqtt/非三方云中转）；产品分类见末尾「云帆」预置
-- 不修改任何已有表结构（纯新增，IOT-18）；命令状态/锁/队列外置 Redis（IOT-12），本表仅审计落库
-- ------------------------------------------------------------------

-- 1. 远程命令日志（get/set 下行审计 + 状态机 PENDING/SENT/SUCCESS/FAIL/TIMEOUT）
--    FDV6-W 报文无 requestId：每设备串行锁保证同一 IMEI 同一时刻仅一条在途命令，响应靠 imei+opt+属性键+时间窗关联（03 §5）
CREATE TABLE IF NOT EXISTS iot_yunfan_command_log (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL COMMENT 'iot_device.id',
 imei varchar(64) NOT NULL COMMENT '设备IMEI(external_device_id,15位)',
 command_type varchar(8) NOT NULL COMMENT 'get/set',
 request_keys varchar(512) DEFAULT NULL COMMENT '请求属性键JSON数组',
 payload varchar(1024) DEFAULT NULL COMMENT '下行厂商报文',
 status varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT/SUCCESS/FAIL/TIMEOUT',
 response varchar(2048) DEFAULT NULL COMMENT '响应原文',
 error_msg varchar(255) DEFAULT NULL COMMENT '失败原因',
 sent_at datetime DEFAULT NULL,
 responded_at datetime DEFAULT NULL,
 timeout_at datetime DEFAULT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_yunfan_cmd_device (device_id, create_time),
 KEY idx_yunfan_cmd_status (status),
 KEY idx_yunfan_cmd_imei (imei, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='云帆远程命令日志';

-- ------------------------------------------------------------------
-- 菜单：云帆设备（页面）+ 按钮 + 维护页隐藏路由（IoT 设备管理挂载，参照维森/三方连接菜单模式）
-- ------------------------------------------------------------------
SET @yunfan_parent = (SELECT parent_id FROM system_menu WHERE component = 'iot/device/device/index' AND deleted = 0 LIMIT 1);
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name, status, visible, keep_alive, always_show, creator, updater)
SELECT '云帆设备', 'iot:yunfan-device:query', 2, 41, @yunfan_parent, 'yunfan', 'lucide:radar', 'iot/yunfan/device/index', 'IotYunfanDevice', 0, 1, 1, 1, '1', '1'
WHERE @yunfan_parent IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-device:query' AND deleted = 0);
SET @yunfan_menu = (SELECT id FROM system_menu WHERE permission = 'iot:yunfan-device:query' AND deleted = 0 LIMIT 1);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆设备新增', 'iot:yunfan-device:create', 3, 1, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-device:create' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆设备修改', 'iot:yunfan-device:update', 3, 2, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-device:update' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆设备删除', 'iot:yunfan-device:delete', 3, 3, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-device:delete' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆命令读取', 'iot:yunfan-command:get', 3, 4, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-command:get' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆命令下发', 'iot:yunfan-command:set', 3, 5, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-command:set' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '云帆命令查询', 'iot:yunfan-command:query', 3, 6, @yunfan_menu, '', 0, '1', '1'
WHERE @yunfan_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:yunfan-command:query' AND deleted = 0);

-- 维护页隐藏路由（visible=0；设备列表行内「维护」按钮跳转，05 §1.4；空 permission，按 component_name 幂等去重，参照 OTA 页面菜单）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name, status, visible, keep_alive, always_show, creator, updater)
SELECT '云帆设备维护', '', 2, 42, @yunfan_parent, 'yunfan-maintenance', '', 'iot/yunfan/device/maintenance/index', 'IotYunfanDeviceMaintenance', 0, 0, 1, 1, '1', '1'
WHERE @yunfan_parent IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE component_name = 'IotYunfanDeviceMaintenance' AND deleted = 0);

-- ------------------------------------------------------------------
-- 产品分类「云帆」：建产品时选择（设备类型=直连设备、协议类型=云帆瑞达；幂等可重复执行）
-- 注：若执行后分类下拉看不到（租户隔离场景），可在后台「产品分类」页面手动新增同名分类
-- ------------------------------------------------------------------
INSERT INTO iot_product_category (name, sort, status, description, creator, updater)
SELECT '云帆', 91, 0, '云帆瑞达 FDV6-W 私有 MQTT 协议直连设备（EMQX）', '1', '1'
WHERE NOT EXISTS (SELECT 1 FROM iot_product_category WHERE name = '云帆' AND deleted = 0);

-- ------------------------------------------------------------------
-- 协议类型字典「云帆瑞达」：产品创建时协议类型选此项（方案②，IOT-18）
-- 前后端据此识别云帆设备：设备列表行内「维护」按钮（productProtocolType === 'yunfan'）
-- ------------------------------------------------------------------
INSERT INTO system_dict_data (dict_type, label, value, sort, status, color_type, css_class, remark, creator, updater)
SELECT 'iot_protocol_type', '云帆瑞达', 'yunfan', 101, 0, 'primary', '', '云帆瑞达 FDV6-W 人体跌倒探测器私有 MQTT 协议（EMQX 直连）', '1', '1'
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'iot_protocol_type' AND value = 'yunfan' AND deleted = 0);