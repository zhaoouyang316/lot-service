-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 变更：guard 九张业务表按全局规范补齐「自增 id 主键 + 通用字段（creator/create_time/updater/update_time/deleted/tenant_id）」。
-- 规范来源：yudao 框架 BaseDO/TenantBaseDO 体系（参照 iot_device 表）；全局规则：id bigint 自增主键，业务键只做唯一索引。
-- 列改名（id 让位）：guard_device_subject.id→subject_id、guard_quick_check_session.id→session_id、guard_fall_alert.id→alert_id；
-- 服务端继续生成 32 位 ASCII 串写入改名后的业务键列，对外 API 值不变（代码 SQL 已同步适配，含 AS 别名保 map key）。
-- 范围排除：guard_integration_exchange_log / iot_integration_exchange_log 的 id 写死在框架公共组件
-- JdbcIntegrationExchangeLog（yudao-common），涉及 guard+iot 双 owner 协同，后续需求统一处理。
-- 幂等：主键重构块按「id 列已是 bigint」判断整体跳过；通用字段逐列 information_schema 判断；可整体重复执行。
-- 执行方式：mysql --default-character-set=utf8mb4 < 本文件（或客户端内 source 本文件），需已 USE 目标库；保留既有数据。
-- DATETIME 使用 JDBC/JVM 时区（Asia/Shanghai）；deleted 列本期仅占位（Guard 现阶段物理删除，查询不感知该列），
-- 切 MyBatis-Plus DO 体系后由 @TableLogic 启用逻辑删除。
-- ---------------------------------------------------------------------------
-- 一、主键重构（id 让位 + 自增主键 + 业务键唯一索引）
-- ---------------------------------------------------------------------------
-- 1. guard_device_subject：VARCHAR(32) 业务串主键 → subject_id 唯一业务键 + 自增 id 主键
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_device_subject DROP PRIMARY KEY, CHANGE COLUMN id subject_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT ''主体业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）'' AFTER tenant_id, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_subject_sid(tenant_id, subject_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 2. guard_subject_device：复合主键 → 自增 id 主键 + (tenant_id, device_id) 唯一（原防重语义保留）
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_subject_device DROP PRIMARY KEY, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_gsd_device(tenant_id, device_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 3. guard_user_device：复合主键 → 自增 id 主键 + (tenant_id, member_id, device_id) 唯一
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_user_device' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_user_device DROP PRIMARY KEY, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_gud_claim(tenant_id, member_id, device_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 4. guard_subject_member：复合主键 → 自增 id 主键 + (tenant_id, subject_id, member_id) 唯一
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_subject_member DROP PRIMARY KEY, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_gsm_grant(tenant_id, subject_id, member_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 5. guard_quick_check_session：VARCHAR(32) 业务串主键 → session_id 唯一业务键 + 自增 id 主键
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_session' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_quick_check_session DROP PRIMARY KEY, CHANGE COLUMN id session_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT ''会话业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）'' AFTER tenant_id, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_qcs_sid(tenant_id, session_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 6. guard_quick_check_report：主键(session_id) → 自增 id 主键 + session_id 唯一（一会话一报告语义保留）
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_quick_check_report DROP PRIMARY KEY, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_qcr_session(session_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 7. guard_fall_alert：VARCHAR(32) 业务串主键 → alert_id 唯一业务键 + 自增 id 主键
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_fall_alert' AND COLUMN_NAME='id' AND DATA_TYPE='bigint')=0,
  'ALTER TABLE guard_fall_alert DROP PRIMARY KEY, CHANGE COLUMN id alert_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT ''告警业务键（服务端生成32位ASCII，租户内唯一；对外契约不变）'' AFTER tenant_id, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT COMMENT ''编号（自增主键）'' FIRST, ADD PRIMARY KEY(id), ADD UNIQUE KEY uk_alert_aid(tenant_id, alert_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 8/9. guard_quick_check_action 与 guard_callback_inbox 已是 BIGINT AUTO_INCREMENT 主键，无需重构。
-- ---------------------------------------------------------------------------
-- 二、通用字段补齐（逐列幂等；全部带 DEFAULT，存量 INSERT 不改即可继续工作）
-- ---------------------------------------------------------------------------
-- guard_device_subject：缺 update_time / creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='update_time')=0,'ALTER TABLE guard_device_subject ADD COLUMN update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''更新时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_device_subject ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_device_subject ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_device_subject' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_device_subject ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_subject_device：缺 create_time / creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='create_time')=0,'ALTER TABLE guard_subject_device ADD COLUMN create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''创建时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_subject_device ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_subject_device ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_device' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_subject_device ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_user_device：缺 update_time / creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_user_device' AND COLUMN_NAME='update_time')=0,'ALTER TABLE guard_user_device ADD COLUMN update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''更新时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_user_device' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_user_device ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_user_device' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_user_device ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_user_device' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_user_device ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_subject_member：缺 create_time / creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='create_time')=0,'ALTER TABLE guard_subject_member ADD COLUMN create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''创建时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_subject_member ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_subject_member ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_subject_member' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_subject_member ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_quick_check_session：缺 creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_session' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_quick_check_session ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_session' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_quick_check_session ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_session' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_quick_check_session ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_quick_check_report：缺 create_time / update_time / creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='create_time')=0,'ALTER TABLE guard_quick_check_report ADD COLUMN create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''创建时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='update_time')=0,'ALTER TABLE guard_quick_check_report ADD COLUMN update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''更新时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_quick_check_report ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_quick_check_report ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_report' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_quick_check_report ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_quick_check_action：缺 create_time / update_time / creator / updater / deleted（occurred_at 保留为业务发生时间）
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_action' AND COLUMN_NAME='create_time')=0,'ALTER TABLE guard_quick_check_action ADD COLUMN create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''创建时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_action' AND COLUMN_NAME='update_time')=0,'ALTER TABLE guard_quick_check_action ADD COLUMN update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''更新时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_action' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_quick_check_action ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_action' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_quick_check_action ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_quick_check_action' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_quick_check_action ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_fall_alert：缺 creator / updater / deleted
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_fall_alert' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_fall_alert ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_fall_alert' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_fall_alert ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_fall_alert' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_fall_alert ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- guard_callback_inbox：缺 tenant_id / create_time / update_time / creator / updater / deleted
-- tenant_id 恒 NULL 占位：回调落箱时尚未解析租户（不信回调方传入），解析发生在消费侧。
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='tenant_id')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN tenant_id BIGINT NULL DEFAULT NULL COMMENT ''租户编号（回调落箱时未解析，恒NULL占位）''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='create_time')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''创建时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='update_time')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT ''更新时间''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='creator')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN creator VARCHAR(64) NULL DEFAULT '''' COMMENT ''创建者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='updater')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN updater VARCHAR(64) NULL DEFAULT '''' COMMENT ''更新者''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='guard_callback_inbox' AND COLUMN_NAME='deleted')=0,'ALTER TABLE guard_callback_inbox ADD COLUMN deleted BIT(1) NOT NULL DEFAULT 0 COMMENT ''是否删除''','SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- ---------------------------------------------------------------------------
-- 三、执行后验证：九表 id 应全部为 bigint AUTO_INCREMENT 主键；业务键唯一索引存在
-- ---------------------------------------------------------------------------
SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,EXTRA,COLUMN_KEY FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('guard_device_subject','guard_subject_device','guard_user_device','guard_subject_member','guard_quick_check_session','guard_quick_check_report','guard_quick_check_action','guard_fall_alert','guard_callback_inbox')
   AND COLUMN_NAME IN ('id','subject_id','session_id','alert_id') ORDER BY TABLE_NAME,COLUMN_NAME;
SELECT TABLE_NAME,INDEX_NAME,GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('guard_device_subject','guard_subject_device','guard_user_device','guard_subject_member','guard_quick_check_session','guard_quick_check_report','guard_fall_alert')
   AND INDEX_NAME IN ('uk_subject_sid','uk_gsd_device','uk_gud_claim','uk_gsm_grant','uk_qcs_sid','uk_qcr_session','uk_alert_aid') GROUP BY TABLE_NAME,INDEX_NAME;
