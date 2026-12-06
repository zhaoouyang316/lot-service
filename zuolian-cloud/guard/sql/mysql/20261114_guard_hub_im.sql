-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 14 设计 §5 后台菜单 seeding，共两个页面：
--   ① 中控模拟运维  component=guard/hub-im/index    接口 /admin-api/guard/hub-im/im/token
--   ② 中控设备管理  component=guard/hub-im/overview 接口 /admin-api/guard/hub-im/overview
-- 本文件可整体重复执行：各级均按唯一特征（目录 path=/guard、菜单 component=...）WHERE NOT EXISTS 幂等；
-- id 交给自增不写死，避免与各环境既有菜单冲突；不修改任何既有菜单行。
-- 两菜单共用 permission=guard:hub-im:operate（同一运维闭环，勾选任一即授权两页；
-- AdminGuardHubController 类级 @PreAuthorize 同串，超管默认放行）。
-- 执行后需在后台前端重新登录（或刷新）使动态菜单生效。

-- 1. 一级目录「小享守护」（已存在则复用，不重复创建）
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '小享守护', '', 1, 90, 0, '/guard', 'ep:monitor', NULL, NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE NOT EXISTS (
  SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
);

-- 2. 二级菜单「中控模拟运维」
SET @guard_dir_id = (
  SELECT `id` FROM `system_menu`
  WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
  LIMIT 1
);

INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '中控模拟运维', 'guard:hub-im:operate', 2, 1, @guard_dir_id, 'hub-im', NULL, 'guard/hub-im/index', 'GuardHubIm', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/hub-im/index'
  );

-- 3. 二级菜单「中控设备管理」（设备/影子/家属/守护对象总览，跳转模拟运维）
INSERT INTO `system_menu`
  (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`, `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '中控设备管理', 'guard:hub-im:operate', 2, 2, @guard_dir_id, 'hub-im-overview', NULL, 'guard/hub-im/overview', 'GuardHubImOverview', 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/hub-im/overview'
  );

-- 验证（执行后应各返回 1 行）：
-- SELECT id, name, path, component, permission FROM system_menu WHERE deleted = b'0' AND (path = '/guard' OR component LIKE 'guard/hub-im/%');
