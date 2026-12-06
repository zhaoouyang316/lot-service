-- 2026-11-14 绑定规则统一（用户规则：后台管理与小程序一致，以小程序为准）+ 主控设备ID↔守护对象 1v1 暂时约束
-- 变更：guard_device_subject 加唯一索引 uk_gds_hub_1v1(tenant_id, hub_device_id)。
-- 业务规则：一个主控设备在同一租户内至多服务一个守护对象（NULL 不受限，MySQL 唯一索引允许多行 NULL）。
-- service 层 ensureHub1v1 在写库前拦截并返回可读错误（绑定中控设备/改主控/新建守护带主控三处入口）；
-- 本索引兜底并发窗口（两条事务同时抢同一主控时后提交方 DuplicateKey 报错）。
-- 幂等：索引已存在时跳过，可整体重复执行（与 20261107_guard_subject_hub.sql 同模式）。
-- 执行方式：mysql --default-character-set=utf8mb4 < 本文件（或客户端内 source 本文件），需已 USE 目标库。
-- 执行前请先核对存量冲突（如已有多守护共用同一主控）：
--   SELECT tenant_id, hub_device_id, COUNT(*) AS cnt FROM guard_device_subject
--   WHERE hub_device_id IS NOT NULL GROUP BY tenant_id, hub_device_id HAVING cnt > 1;
--   有结果的租户请先人工归并（保留一个守护对象，其余 UPDATE guard_device_subject SET hub_device_id=NULL）
--   后再执行本脚本，否则加索引会失败。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND INDEX_NAME='uk_gds_hub_1v1')=0,
  'ALTER TABLE guard_device_subject ADD UNIQUE KEY uk_gds_hub_1v1 (tenant_id, hub_device_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 执行后验证：应返回 uk_gds_hub_1v1 一行（NON_UNIQUE=0），列为 tenant_id,hub_device_id。
SELECT INDEX_NAME, NON_UNIQUE, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND INDEX_NAME='uk_gds_hub_1v1' GROUP BY INDEX_NAME, NON_UNIQUE;
