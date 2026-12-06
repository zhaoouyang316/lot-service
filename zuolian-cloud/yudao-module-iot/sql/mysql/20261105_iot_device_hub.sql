-- [IOT-DEPLOY] Guard two-step bind flow, 07 design T4 (2026-11-05, K1-K5 confirmed).
-- hub_device_id: control-hub device id, entered manually at device onboarding (admin device form);
-- one device maps to one hub. Guard never reads this table directly: it consumes the value via
-- IotGuardDeviceApi snapshots (IotGuardDeviceSnapshot.hubDeviceId) and copies it into
-- guard_subject_device.hub_device_id at group binding time.
-- MySQL 5.7 has no ADD COLUMN IF NOT EXISTS: run once per already-executed environment.
ALTER TABLE iot_device ADD COLUMN hub_device_id BIGINT NULL COMMENT '守护中控设备ID（设备入库手动录入，一设备一中控）';
