-- [IOT-DEPLOY] modes=integrated,standalone; owner=IoT（用户决策 2026-11-14）
-- 删除 iot_device.hub_device_id 列：主控归属关系只保留 guard 自有表 ——
--   guard_device_subject.hub_device_id（admin 预设，updateSubjectHub 可修改）
--   guard_subject_device.hub_device_id（绑定行，复制守护对象行值并随 updateSubjectHub 级联）
-- 同步移除：snapshotsByHub API 契约与实现、IotGuardDeviceSnapshot.hubDeviceId、
--   设备 DO/RespVO/SaveReqVO 字段、selectListByHubDeviceId、admin 设备表单/列表/详情的录入项。
-- Guard App step-2 绑定行 hub 改由仓库从守护对象行读取复制（与 assign() 同源）。
-- 存量数据：无需迁移——guard 两表的 hub 值在 07~14 绑定/级联链路中已就位；
--   App 自助创建的守护对象（subject 行 hub 为 NULL）由 admin 在会员守护页设置后级联生效。
-- 幂等：information_schema 判断列存在才 DROP，可整体重复执行。
-- 执行方式：mysql --default-character-set=utf8mb4 < 本文件（或客户端 source 本文件），需已 USE 目标库。
-- 说明：20261105_iot_device_hub.sql（加列历史脚本）保留存档；新库基线 CREATE 不含该列，无需执行本文件。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='iot_device' AND COLUMN_NAME='hub_device_id')>0,
  'ALTER TABLE iot_device DROP COLUMN hub_device_id','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
