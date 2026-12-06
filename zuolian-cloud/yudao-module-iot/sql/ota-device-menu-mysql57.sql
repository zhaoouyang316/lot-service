-- ------------------------------------------------------------------
-- OTA 设备管理菜单 + 权限按钮（用户手动执行；幂等，可重复执行）
-- 用途：后台「OTA 增量更新」设备管理页面（vben views/iot/ota/device/index.vue）
-- 挂载：运维管理（id=901）下，与「OTA 固件」菜单并列，sort=2
-- 权限：iot:ota-device:query 查询 / iot:ota-device:update 登记固件 / iot:ota-device:trigger 触发检查
-- 依赖：无表结构变更（复用 iot_device.firmware_id 与 OTA 三表）
-- ------------------------------------------------------------------

-- 1. 菜单（type=2 页面菜单）
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'OTA 设备', '', 2, 2, 901, 'ota/device', 'fa-solid:mobile-screen-button', 'iot/ota/device/index', 'IoTOtaDevice', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `name` = 'OTA 设备' AND `parent_id` = 901 AND `deleted` = b'0');

-- 2. 取菜单编号
SET @otaDeviceMenuId = (SELECT `id` FROM `system_menu` WHERE `name` = 'OTA 设备' AND `parent_id` = 901 AND `deleted` = b'0' LIMIT 1);

-- 3. 按钮权限（type=3）
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'OTA 设备查询', 'iot:ota-device:query', 3, 1, @otaDeviceMenuId, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'iot:ota-device:query' AND `deleted` = b'0');

INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'OTA 设备固件登记', 'iot:ota-device:update', 3, 2, @otaDeviceMenuId, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'iot:ota-device:update' AND `deleted` = b'0');

INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'OTA 设备触发检查', 'iot:ota-device:trigger', 3, 3, @otaDeviceMenuId, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'iot:ota-device:trigger' AND `deleted` = b'0');
