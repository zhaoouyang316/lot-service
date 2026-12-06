-- [IOT-DEPLOY] Guard-owned additive migration; MySQL 5.7. Run manually before enabling guard.device.enabled.
-- Existing guard_measurement_design.sql is an unimplemented draft, not this feature's prerequisite.
-- No automatic DDL/data import; no real device/subject/member grants are seeded.
-- 本文件可整体重复执行：建表为 IF NOT EXISTS；列升级为 information_schema 幂等判断（见文件尾部）。
-- 2026-11-14 表结构规范（20261114_guard_table_spec.sql）已同步进本基线 CREATE：自增 id 主键 + subject_id/session_id 业务键 + 通用字段；存量库执行该迁移脚本即可对齐。
-- 所有字段与表均带中文 COMMENT；已按旧版建过的表重跑本文件不会自动补备注，处理方式见文件尾部说明。
-- [IOT-DEPLOY] owner_member_id: subject ownership per 2026-11-05 two-step bind flow (07 design T2).
-- NULL = tenant-level subject created by admin (not shown in App my-list).
CREATE TABLE IF NOT EXISTS guard_device_subject (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '主体业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）',
 name VARCHAR(64) NOT NULL COMMENT '主体名称（如长辈姓名或称呼）',
 owner_member_id BIGINT NULL COMMENT '归属会员ID（NULL=管理员创建的租户级主体，App我的列表不显示）',
 hub_device_id BIGINT NULL COMMENT '守护中控设备ID（分组绑定时经IoT API复制，一设备一中控）',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_subject_sid(tenant_id, subject_id),
 KEY idx_subject_tenant(tenant_id),
 KEY idx_subject_owner(tenant_id, owner_member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='守护主体表（家庭档案，一档案多设备多成员）';
-- [IOT-DEPLOY] hub_device_id: control-hub device id copied from IoT device table via API (07 design T3);
-- one device maps to one hub. Guard never reads the IoT table directly.
CREATE TABLE IF NOT EXISTS guard_subject_device (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 device_id BIGINT NOT NULL COMMENT 'IoT设备ID',
 subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '主体ID',
 hub_device_id BIGINT NULL COMMENT '守护中控设备ID（分组绑定时经IoT API复制，一设备一中控）',
 version INT NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_gsd_device(tenant_id, device_id),
 KEY idx_subject_device(tenant_id, subject_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='主体-设备分组绑定表（两步绑定第二步）';
-- [IOT-DEPLOY] guard_user_device: step-1 user-device association per 2026-11-05 two-step bind flow
-- (07 design T1). New table, no ALTER needed. Idempotent per (tenant,member,device).
CREATE TABLE IF NOT EXISTS guard_user_device (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 member_id BIGINT NOT NULL COMMENT '会员ID',
 device_id BIGINT NOT NULL COMMENT 'IoT设备ID',
 create_time DATETIME(3) NOT NULL COMMENT '绑定时间',
 update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_gud_claim(tenant_id, member_id, device_id),
 KEY idx_user_device(tenant_id, device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户-设备绑定表（两步绑定第一步，按租户+会员+设备幂等）';
-- [IOT-DEPLOY] role: group role per 2026-11-05 A-light decision: OWNER/MEMBER/VIEWER, default MEMBER.
CREATE TABLE IF NOT EXISTS guard_subject_member (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '主体ID',
 member_id BIGINT NOT NULL COMMENT '会员ID',
 enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用（1启用 0停用）',
 role VARCHAR(16) NOT NULL DEFAULT 'MEMBER' COMMENT '家庭角色：OWNER主人/MEMBER成员/VIEWER访客，默认MEMBER',
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_gsm_grant(tenant_id, subject_id, member_id),
 KEY idx_member_subject(tenant_id, member_id, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='主体成员表（家庭分组角色与授权）';
CREATE TABLE IF NOT EXISTS guard_quick_check_session (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 session_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '会话业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）',
 member_id BIGINT NOT NULL COMMENT '发起会员ID',
 device_id BIGINT NOT NULL COMMENT '发起时IoT设备ID',
 subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '主体ID',
 serial_no VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '设备序列号',
 report_id VARCHAR(31) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '三方报告ID',
 request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '发起请求ID（同租户+会员幂等键）',
 start_status VARCHAR(24) NOT NULL COMMENT '启动状态',
 report_status VARCHAR(24) NOT NULL COMMENT '报告状态',
 lifecycle_status VARCHAR(32) NOT NULL COMMENT '生命周期状态',
 active_device_id BIGINT NULL COMMENT '当前生效设备ID（同主体换设备体检时切换）',
 notice_received_at DATETIME(3) NULL COMMENT '设备完成通知到达时间',
 report_ready_at DATETIME(3) NULL COMMENT '报告就绪时间',
 lease_owner VARCHAR(32) NULL COMMENT '拉取租约持有者（多实例抢占）',
 lease_until DATETIME(3) NULL COMMENT '拉取租约到期时间',
 iot_acknowledged TINYINT NOT NULL DEFAULT 0 COMMENT 'IoT是否已确认启动（0否 1是）',
 attempt_count INT NOT NULL DEFAULT 0 COMMENT '报告拉取尝试次数',
 next_run_at DATETIME(3) NULL COMMENT '下次拉取时间',
 last_error VARCHAR(256) NULL COMMENT '最近一次错误描述',
 version INT NOT NULL DEFAULT 1 COMMENT '乐观锁版本号',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_qcs_sid(tenant_id, session_id),
 UNIQUE KEY uk_report_id(report_id),
 UNIQUE KEY uk_start_request(tenant_id, member_id, request_id),
 UNIQUE KEY uk_active_device(tenant_id, active_device_id),
 KEY idx_session_owner(tenant_id, member_id, device_id, create_time),
 KEY idx_fetch_due(report_status, next_run_at, lease_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='守护快检会话表（持久化查询任务，无进程内存队列）';
-- Session acts as durable query-task row: no process-memory queue, no extra MQ required.
CREATE TABLE IF NOT EXISTS guard_quick_check_report (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键，2026-11-14表结构规范）',
 session_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '会话ID',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 raw_response JSON NOT NULL COMMENT '三方原始响应JSON',
 report_data JSON NOT NULL COMMENT '解析后的报告数据JSON',
 fetched_at DATETIME(3) NOT NULL COMMENT '报告拉取时间',
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_qcr_session(session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='守护快检报告表（一会话一报告）';
CREATE TABLE IF NOT EXISTS guard_quick_check_action (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '动作ID',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 session_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '会话ID',
 action VARCHAR(32) NOT NULL COMMENT '动作类型',
 detail VARCHAR(256) NULL COMMENT '动作详情',
 occurred_at DATETIME(3) NOT NULL COMMENT '发生时间',
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 KEY idx_action_session(tenant_id, session_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='守护快检动作流水表';
-- ---------------------------------------------------------------------------
-- 列升级（已按旧版建表的环境执行；information_schema 幂等判断，可重复执行）
-- ---------------------------------------------------------------------------
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='owner_member_id')=0,'ALTER TABLE guard_device_subject ADD COLUMN owner_member_id BIGINT NULL COMMENT ''归属会员ID（NULL=管理员创建的租户级主体，App我的列表不显示）'' AFTER name','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='hub_device_id')=0,'ALTER TABLE guard_subject_device ADD COLUMN hub_device_id BIGINT NULL COMMENT ''守护中控设备ID（分组绑定时经IoT API复制，一设备一中控）'' AFTER subject_id','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='role')=0,'ALTER TABLE guard_subject_member ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT ''MEMBER'' COMMENT ''家庭角色：OWNER主人/MEMBER成员/VIEWER访客，默认MEMBER'' AFTER enabled','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- Administration endpoints retain existing framework access auditing; permissions are assigned separately.
-- DATETIME uses JDBC/JVM timezone. Keep Guard instances/connection timezone consistent (Asia/Shanghai here).
-- 已按旧版建过的表：CREATE IF NOT EXISTS 与上方幂等 ALTER 均不会为已存在的表/列补 COMMENT。
-- 补备注方式：测试库无业务数据时可 DROP 上述 guard_* 表后重跑本文件（一次到位）；
-- 有数据需保留时对目标列执行 MODIFY COLUMN 补 COMMENT（MODIFY 必须写完整列定义）。
