-- Android OTA 增量更新（P0 全量包闭环）；MySQL 5.7；可重复执行。
-- 背景：Android 中控设备复用 iot_device / iot_ota_firmware / iot_ota_task / iot_ota_task_record，
--      升级任务需要任务级"更新策略"（0=可选升级、1=强制升级），下发给设备的指令携带 strategy 字段。
-- 字段：iot_ota_task.strategy，tinyint，0=可选升级（默认，设备提醒后由用户确认）、1=强制升级。
-- 兼容：字段缺省 0，已有任务行为不变；无其他表变更，不写死产品/设备记录（由管理端操作创建）。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_ota_task' AND COLUMN_NAME='strategy')=0,'ALTER TABLE iot_ota_task ADD COLUMN strategy tinyint NOT NULL DEFAULT 0 COMMENT ''更新策略：0=可选升级、1=强制升级''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
