-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 2026-11-24 告警三源泛化（跌倒/心跳/呼救，厂商协议 V1.3「状态变化上报」定版）：
--   ① guard_fall_alert 增量列：alert_type（FALL/HEARTBEAT/HELP，存量行默认 FALL）+
--      处理列（04 §7.3 一期人工处理：handle_status/handler_*/handle_time/handle_remark）
--   ② 后台「告警管理」页面菜单 + 查询/处理按钮权限（此前 guard:fall-alert:* 权限无 seeding）
-- 本文件可整体重复执行：列存在性经 information_schema 判定幂等；菜单按 component/permission 幂等；
-- 不覆盖任何存量数据（存量告警行 alert_type 默认 FALL，语义与原表一致）。

-- 1. 增量列（MySQL 5.7 无 ADD COLUMN IF NOT EXISTS，经 information_schema 幂等）
SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'alert_type');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN alert_type VARCHAR(16) NOT NULL DEFAULT ''FALL'' COMMENT ''告警类型：FALL跌倒/HEARTBEAT心跳异常/HELP语音呼救'' AFTER imei', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'handle_status');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN handle_status VARCHAR(16) NOT NULL DEFAULT ''UNHANDLED'' COMMENT ''处理状态：UNHANDLED未处理/CONFIRMED已确认/FALSE_ALARM误报'' AFTER read_status', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'handler_type');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN handler_type VARCHAR(8) NULL COMMENT ''处理人类型：ADMIN''', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'handler_id');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN handler_id VARCHAR(64) NULL COMMENT ''处理人ID（admin 用户）''', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'handle_time');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN handle_time DATETIME(3) NULL COMMENT ''处理时间''', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND COLUMN_NAME = 'handle_remark');
SET
@ddl := IF(@col = 0, 'ALTER TABLE guard_fall_alert ADD COLUMN handle_remark VARCHAR(256) NULL COMMENT ''处理备注''', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

-- 2. 过滤索引（类型/处理状态筛选；存在性幂等）
SET
@idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND INDEX_NAME = 'idx_alert_type');
SET
@ddl := IF(@idx = 0, 'ALTER TABLE guard_fall_alert ADD KEY idx_alert_type (tenant_id, alert_type, create_time)', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SET
@idx := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'guard_fall_alert' AND INDEX_NAME = 'idx_alert_handle');
SET
@ddl := IF(@idx = 0, 'ALTER TABLE guard_fall_alert ADD KEY idx_alert_handle (tenant_id, handle_status, create_time)', 'SELECT 1');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

-- 3. 后台菜单「告警管理」（一级目录「小享守护」不存在时先补，与 voip_menu 同特征幂等）
INSERT INTO `system_menu`
(`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`,
 `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '小享守护',
       '',
       1,
       90,
       0,
       '/guard',
       'ep:monitor',
       NULL,
       NULL,
       0,
       b'1',
       b'1',
       b'1',
       '1',
       NOW(),
       '1',
       NOW(),
       b'0' WHERE NOT EXISTS (
  SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
);
SET
@guard_dir_id := (
  SELECT `id` FROM `system_menu`
  WHERE `deleted` = b'0' AND `type` = 1 AND `parent_id` = 0 AND `path` = '/guard'
  LIMIT 1
);
INSERT INTO `system_menu`
(`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`,
 `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '告警管理',
       '',
       2,
       6,
       @guard_dir_id,
       'alert',
       NULL,
       'guard/alert/index',
       'GuardAlert',
       0,
       b'1',
       b'1',
       b'1',
       '1',
       NOW(),
       '1',
       NOW(),
       b'0' WHERE @guard_dir_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/alert/index'
  );

SET
@alert_menu_id := (
  SELECT `id` FROM `system_menu` WHERE `deleted` = b'0' AND `type` = 2 AND `component` = 'guard/alert/index' LIMIT 1
);
INSERT INTO `system_menu`
(`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`,
 `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '告警查询',
       'guard:fall-alert:query',
       3,
       1,
       @alert_menu_id,
       '',
       '',
       '',
       '',
       0,
       b'1',
       b'1',
       b'1',
       '1',
       NOW(),
       '1',
       NOW(),
       b'0' WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:fall-alert:query');
INSERT INTO `system_menu`
(`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`, `component_name`, `status`, `visible`,
 `keep_alive`, `always_show`, `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '告警处理',
       'guard:fall-alert:handle',
       3,
       2,
       @alert_menu_id,
       '',
       '',
       '',
       '',
       0,
       b'1',
       b'1',
       b'1',
       '1',
       NOW(),
       '1',
       NOW(),
       b'0' WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `deleted` = b'0' AND `permission` = 'guard:fall-alert:handle');

-- 验证（执行后应返回 1 行页面菜单 + 2 行按钮）：
-- SELECT id, name, path, component, permission FROM system_menu WHERE deleted = b'0' AND (component = 'guard/alert/index' OR permission LIKE 'guard:fall-alert:%');
