-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 守护跌倒告警表：消费 IoT 实时 alarm 事件（fallStatus=1）按接收人一行落库。
-- 本文件可整体重复执行：建表为 IF NOT EXISTS；无自动 DDL/数据导入；不 seed 真实设备/主体/会员。
-- 所有字段与表均带中文 COMMENT；VARCHAR(32) ascii_bin 服务端生成 ID、DATETIME(3)、JSON、utf8mb4。
-- 2026-11-14 表结构规范（20261114_guard_table_spec.sql）已同步进本基线 CREATE：自增 id 主键 + alert_id 业务键 + 通用字段；存量库执行该迁移脚本即可对齐。
-- 唯一键 (event_id, member_id)：Redis Pub/Sub 多实例都收到同一事件，按接收人幂等收敛（镜像 guard_callback_inbox）。
-- notify_status/lease/attempt 列为二期微信订阅消息持久化推送 worker 预留（本期仅落库 + 小程序实时告警）.
CREATE TABLE IF NOT EXISTS guard_fall_alert (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 alert_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '告警业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）',
 event_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'IoT实时事件messageId（UUID，去重键）',
 device_id BIGINT NOT NULL COMMENT 'IoT设备ID',
 subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '守护主体ID',
 member_id BIGINT NOT NULL COMMENT '接收会员ID（按接收人展开，一事件多行）',
 imei VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '设备IMEI（supplierDeviceId）',
 fall_status TINYINT NOT NULL COMMENT '跌倒状态（1跌倒，触发源）',
 alarm_data JSON NOT NULL COMMENT '告警快照JSON（fallStatus/someoneExists/motionStatus/movementSigns/receivedTime）',
 received_at DATETIME(3) NOT NULL COMMENT 'IoT事件接收时间（服务端时间）',
 notify_status VARCHAR(24) NOT NULL DEFAULT 'WAITING' COMMENT '推送状态：WAITING待推送/PUSHING推送中/PUSHED已推送/FAILED失败/SKIPPED跳过（二期worker）',
 attempt_count INT NOT NULL DEFAULT 0 COMMENT '推送尝试次数（二期有界重试，不盲重试）',
 next_run_at DATETIME(3) NULL COMMENT '下次推送时间（二期租约扫描）',
 lease_owner VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '推送租约持有者（二期多实例抢占）',
 lease_until DATETIME(3) NULL COMMENT '推送租约到期时间（二期CAS）',
 last_error VARCHAR(256) NULL COMMENT '最近一次推送错误描述',
 read_status TINYINT NOT NULL DEFAULT 0 COMMENT '小程序是否已读（0未读 1已读）',
 version INT NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_alert_aid(tenant_id, alert_id),
 UNIQUE KEY uk_event_member(event_id, member_id),
 KEY idx_alert_member(tenant_id, member_id, read_status, create_time),
 KEY idx_alert_device(tenant_id, device_id, create_time),
 KEY idx_push_due(notify_status, next_run_at, lease_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='守护跌倒告警表（按接收人一行，消费IoT alarm事件落库+二期微信订阅消息推送）';
-- 权限 guard:fall-alert:query 与既有 guard:device:assign 一致，由系统菜单单独 seeding，不在本 DDL 内.
-- DATETIME 使用 JDBC/JVM 时区；保持 Guard 实例/连接时区一致（Asia/Shanghai）；不覆盖用户数据。
