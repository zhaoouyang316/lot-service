-- ------------------------------------------------------------------
-- 维森感知 TCP 私有协议对接 V3：5 张表 + 菜单（MySQL 5.7；幂等，可重复执行）
-- [IOT-DEPLOY] modes=integrated,standalone; owner=iot-server
-- 设计：Obsidian 需求文档/小享守护/维森感知/TCP接口设计/TCP接口设计.md（V3，D1-D11）
-- 设备主档复用 iot_device：device_type=0（直连设备，私有 TCP 直连 48092）、external_device_id=SC
-- 维森产品：设备类型选「直连设备」、协议类型选「维森感知」（weisensing；非 mqtt/非三方云中转）；产品分类见末尾「维森」预置
-- 不修改任何已有表结构（纯新增，D5）
-- ------------------------------------------------------------------

-- 1. 设备扩展信息（0x01/0x02 上报留存；server_address 为 0x6A 改配的长期回显确认）
CREATE TABLE IF NOT EXISTS iot_weisensing_device_info (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL COMMENT 'iot_device.id',
 sc_code varchar(16) NOT NULL COMMENT '设备SC编号(4B小端无符号十进制,<=10位)',
 production_date varchar(16) DEFAULT NULL COMMENT '生产日期(0x01 8B ASCII)',
 app_version int DEFAULT NULL COMMENT 'val=(day<<11)|(month<<6)|(year-2000)',
 boot_version int DEFAULT NULL,
 wifi_mac varchar(32) DEFAULT NULL,
 bluetooth_mac varchar(32) DEFAULT NULL,
 iccid varchar(32) DEFAULT NULL COMMENT '20B;全0=无4G',
 network_type tinyint DEFAULT NULL COMMENT '0 WiFi/1 4G',
 blood_pressure_authorized tinyint DEFAULT NULL,
 sleep_authorized tinyint DEFAULT NULL,
 sensor_status tinyint DEFAULT NULL,
 wifi_ip_mode tinyint DEFAULT NULL,
 wifi_ip varchar(64) DEFAULT NULL,
 wifi_netmask varchar(64) DEFAULT NULL,
 wifi_gateway varchar(64) DEFAULT NULL,
 wifi_ssid varchar(64) DEFAULT NULL,
 server_address varchar(128) DEFAULT NULL COMMENT '0x02心跳回显当前指向(与目标不一致时后台标黄)',
 server_port int DEFAULT NULL,
 last_heartbeat_time datetime DEFAULT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 UNIQUE KEY uk_weisensing_device (device_id),
 UNIQUE KEY uk_weisensing_sc (sc_code),
 KEY idx_weisensing_info_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='维森设备扩展信息';

-- 2. 远程命令日志（下行审计 + 分级重试计数 + 0x6A 断连旁证备注）
CREATE TABLE IF NOT EXISTS iot_weisensing_command_log (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL,
 command tinyint NOT NULL COMMENT '命令码(如0x6A=106)',
 command_name varchar(32) NOT NULL,
 payload_hex varchar(512) DEFAULT NULL COMMENT '下行DATA十六进制',
 status varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT/ACKED/TIMEOUT/FAILED',
 error varchar(255) DEFAULT NULL COMMENT '含 connection-closed-after-config 断连旁证备注',
 ack_payload_hex varchar(512) DEFAULT NULL,
 ack_time datetime DEFAULT NULL,
 retry_count int NOT NULL DEFAULT 0,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_weisensing_cmd_device (device_id, create_time),
 KEY idx_weisensing_cmd_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='维森远程命令日志';

-- 3. 告警记录（0x0C 呼叫/0x0F SOS/液体/离床异常等）
CREATE TABLE IF NOT EXISTS iot_weisensing_alarm_record (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL,
 alarm_type varchar(16) NOT NULL COMMENT 'SOS/CALL/BED_ABNORMAL/LIQUID/OFF_BED/ON_BED',
 alarm_level tinyint NOT NULL DEFAULT 1,
 detail varchar(512) DEFAULT NULL COMMENT 'JSON',
 device_time datetime DEFAULT NULL COMMENT '设备TIME字段时间',
 handle_status tinyint NOT NULL DEFAULT 0 COMMENT '0未处理/1已处理',
 handler varchar(64) DEFAULT NULL,
 handle_time datetime DEFAULT NULL,
 handle_remark varchar(255) DEFAULT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_weisensing_alarm_device (device_id, create_time),
 KEY idx_weisensing_alarm_tenant (tenant_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='维森告警记录';

-- 4. 固件登记（厂商提供 bin；pack_size 实测 2019，升级开始后不可变）
CREATE TABLE IF NOT EXISTS iot_weisensing_firmware (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 version_raw int NOT NULL COMMENT '协议版本值 val=(day<<11)|(month<<6)|(year-2000),VERIFIED比对用',
 version_text varchar(32) NOT NULL COMMENT '展示用,如 v1.2.3(解析自version_raw)',
 file_path varchar(255) NOT NULL COMMENT 'firmware-dir 下相对路径',
 file_size int NOT NULL,
 sha256 char(64) NOT NULL COMMENT '完整性留档,人工比对厂商清单',
 pack_size int NOT NULL DEFAULT 2019 COMMENT '每包DATA字节数(厂商实测2019;升级开始后不可变)',
 pack_num int NOT NULL COMMENT 'ceil(file_size/pack_size)',
 status varchar(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
 remark varchar(255) DEFAULT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_weisensing_fw_version (version_raw)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='维森固件登记';

-- 5. OTA 升级会话（状态机 PENDING/ANNOUNCED/TRANSFERRING/COMPLETE/VERIFIED/失败终态）
CREATE TABLE IF NOT EXISTS iot_weisensing_ota_session (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id bigint NOT NULL DEFAULT 0,
 device_id bigint NOT NULL,
 firmware_id bigint NOT NULL,
 trigger_mode varchar(16) NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL后台发起/DEVICE 0x0B询问触发',
 status varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ANNOUNCED/TRANSFERRING/COMPLETE/VERIFIED/CANCELED/FAILED',
 current_pack int NOT NULL DEFAULT 0,
 total_pack int NOT NULL DEFAULT 0,
 retry_count int NOT NULL DEFAULT 0,
 start_time datetime DEFAULT NULL,
 finish_time datetime DEFAULT NULL,
 error varchar(255) DEFAULT NULL,
 creator varchar(64) DEFAULT '', create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updater varchar(64) DEFAULT '', update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 deleted bit(1) NOT NULL DEFAULT b'0',
 KEY idx_weisensing_ota_device (device_id, create_time),
 KEY idx_weisensing_ota_status (status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='维森OTA升级会话';

-- ------------------------------------------------------------------
-- 菜单：维森设备（页面）+ 按钮（IoT 设备管理挂载，参照三方连接菜单模式）
-- ------------------------------------------------------------------
SET @weisensing_parent = (SELECT parent_id FROM system_menu WHERE component = 'iot/device/device/index' AND deleted = 0 LIMIT 1);
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name, status, visible, keep_alive, always_show, creator, updater)
SELECT '维森设备', 'iot:weisensing-device:query', 2, 40, @weisensing_parent, 'weisensing', 'lucide:bed-single', 'iot/weisensing/device/index', 'IotWeisensingDevice', 0, 1, 1, 1, '1', '1'
WHERE @weisensing_parent IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-device:query' AND deleted = 0);
SET @weisensing_menu = (SELECT id FROM system_menu WHERE permission = 'iot:weisensing-device:query' AND deleted = 0 LIMIT 1);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森设备修改', 'iot:weisensing-device:update', 3, 1, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-device:update' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森命令下发', 'iot:weisensing-command:send', 3, 2, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-command:send' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森固件上传', 'iot:weisensing-firmware:upload', 3, 3, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-firmware:upload' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森升级发起', 'iot:weisensing-ota:start', 3, 4, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-ota:start' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森升级取消', 'iot:weisensing-ota:cancel', 3, 5, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-ota:cancel' AND deleted = 0);

-- m1-9：Admin API 五组按钮权限补齐（与 §9 权限清单对齐；与上块同栿式幂等可重复执行）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森设备新增', 'iot:weisensing-device:create', 3, 6, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-device:create' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森设备删除', 'iot:weisensing-device:delete', 3, 7, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-device:delete' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森命令查询', 'iot:weisensing-command:query', 3, 8, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-command:query' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森告警查询', 'iot:weisensing-alarm:query', 3, 9, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-alarm:query' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森告警处理', 'iot:weisensing-alarm:handle', 3, 10, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-alarm:handle' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森固件查询', 'iot:weisensing-firmware:query', 3, 11, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-firmware:query' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森固件修改', 'iot:weisensing-firmware:update', 3, 12, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-firmware:update' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森固件删除', 'iot:weisensing-firmware:delete', 3, 13, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-firmware:delete' AND deleted = 0);

INSERT INTO system_menu (name, permission, type, sort, parent_id, path, status, creator, updater)
SELECT '维森升级查询', 'iot:weisensing-ota:query', 3, 14, @weisensing_menu, '', 0, '1', '1'
WHERE @weisensing_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'iot:weisensing-ota:query' AND deleted = 0);

-- ------------------------------------------------------------------
-- 产品分类「维森」：建产品时选择（设备类型=直连设备、协议类型=维森感知；幂等可重复执行）
-- 注：若执行后分类下拉看不到（租户隔离场景），可在后台「产品分类」页面手动新增同名分类
-- ------------------------------------------------------------------
INSERT INTO iot_product_category (name, sort, status, description, creator, updater)
SELECT '维森', 90, 0, '维森感知私有 TCP 协议直连设备（48092）', '1', '1'
WHERE NOT EXISTS (SELECT 1 FROM iot_product_category WHERE name = '维森' AND deleted = 0);

-- ------------------------------------------------------------------
-- 协议类型字典「维森感知」：产品创建时协议类型选此项（2026-11-13 定版，IOT-18）
-- 前后端据此识别维森设备：设备列表行内「维护」按钮（productProtocolType === 'weisensing'）
-- ------------------------------------------------------------------
INSERT INTO system_dict_data (dict_type, label, value, sort, status, color_type, css_class, remark, creator, updater)
SELECT 'iot_protocol_type', '维森感知', 'weisensing', 100, 0, 'primary', '', '维森感知厂商私有 TCP 协议（48092 直连）', '1', '1'
WHERE NOT EXISTS (SELECT 1 FROM system_dict_data WHERE dict_type = 'iot_protocol_type' AND value = 'weisensing' AND deleted = 0);
