-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 2026-11-23 VOIP 后台菜单 seeding，三个页面（05_后台管理交互设计）：
--   ① VOIP 设备注册  component=guard/voip/device/index  接口 /admin-api/guard/voip/device/page + re-register
--   ② VOIP 通话记录  component=guard/voip/call/index    接口 /admin-api/guard/voip/call/page
--   ③ VOIP 授权关系  component=guard/voip/auth/index    接口 /admin-api/guard/voip/auth/page
-- 本文件可整体重复执行：各级均按唯一特征（目录 path=/guard、菜单 component=...）WHERE NOT EXISTS 幂等；
-- id 交给自增不写死；不修改任何既有菜单行。
-- 权限与 GuardVoipManageController @PreAuthorize 逐串对应；超管默认放行。
-- 执行后需在后台前端重新登录（或刷新）使动态菜单生效。

-- 1. 一级目录「小享守护」（已存在则复用）
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '小享守护', '', 1, 90, 0, '/guard', 'ep:monitor', NULL, NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (
  SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
);
SET @guard_dir_id = (
  SELECT `id` FROM `system_menu`
  WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
  LIMIT 1
);

-- 2. 二级菜单「VOIP 设备注册」
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 设备注册', '', 2, 3, @guard_dir_id, 'voip-device', NULL, 'guard/voip/device/index', 'GuardVoipDevice', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/device/index'
  );

-- 3. 按钮权限（挂设备注册菜单下）
SET @voip_device_menu_id = (
  SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/device/index' LIMIT 1
);
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 设备查询', 'guard:voip-device:query', 3, 1, @voip_device_menu_id, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:voip-device:query');
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 设备重新注册', 'guard:voip-device:re-register', 3, 2, @voip_device_menu_id, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:voip-device:re-register');

-- 4. 二级菜单「VOIP 通话记录」+ 按钮权限
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 通话记录', '', 2, 4, @guard_dir_id, 'voip-call', NULL, 'guard/voip/call/index', 'GuardVoipCall', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/call/index'
  );
SET @voip_call_menu_id = (
  SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/call/index' LIMIT 1
);
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 通话记录查询', 'guard:voip-call:query', 3, 1, @voip_call_menu_id, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:voip-call:query');

-- 5. 二级菜单「VOIP 授权关系」+ 按钮权限
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 授权关系', '', 2, 5, @guard_dir_id, 'voip-auth', NULL, 'guard/voip/auth/index', 'GuardVoipAuth', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/auth/index'
  );
SET @voip_auth_menu_id = (
  SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/voip/auth/index' LIMIT 1
);
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'VOIP 授权关系查询', 'guard:voip-auth:query', 3, 1, @voip_auth_menu_id, '', '', '', '', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:voip-auth:query');

-- 验证（执行后应返回 3 行页面菜单 + 4 行按钮）：
-- SELECT id, name, path, component, permission FROM system_menu WHERE deleted = b'0' AND (component LIKE 'guard/voip/%' OR permission LIKE 'guard:voip-%');
