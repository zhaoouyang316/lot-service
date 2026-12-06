-- [IOT-DEPLOY] modes=integrated,standalone; owner=guard-server
-- 微信硬件 VOIP（设备直连安卓 WMPF）：家属小程序 ↔ 中控屏语音通话的 guard 域配套表。
-- 设计稿：Obsidian 需求文档/小享守护/IM/小程序对接语音通话/01_表结构设计.md（2026-11-23）。
-- 本文件可整体重复执行：建表 IF NOT EXISTS；无自动 DDL/数据导入；不 seed 设备/会员。
-- 表规范对齐 20261114_guard_table_spec.sql：自增 id 主键 + VARCHAR(32) ascii_bin 业务键 + 通用字段。
-- 通话状态机：10呼叫中/20已接通/30已结束/40未接听/50已拒绝/60已取消（终态后事件幂等忽略）。
-- 媒体流与呼叫信令不经自建服务器（设备直连微信）；本表只存记录（双端上报合并 + 60s 兜底）。
-- 权限 guard:voip-device:query / guard:voip-call:query / guard:voip-auth:query 由系统菜单单独 seeding，不在本 DDL 内。

-- 微信设备注册表：一台中控一行；建档/管理页触发服务端调 wecooper addDevice，结果落此表。
CREATE TABLE IF NOT EXISTS guard_voip_device (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 hub_device_id BIGINT NOT NULL COMMENT '中控设备IoT平台ID（guard_device_subject.hub_device_id 同源）',
 device_name VARCHAR(64) NOT NULL COMMENT '中控设备编号（XXSH…，X-Hub-Id 同一命名空间）',
 sn VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '微信侧设备序列号（addDevice 入参，取 XXSH 编号）',
 model_id VARCHAR(32) NOT NULL COMMENT '微信设备类型编号（平台分配，全局同值落列便于追溯）',
 register_status TINYINT NOT NULL DEFAULT 0 COMMENT '注册状态：0待注册 1已注册 2注册失败',
 register_time DATETIME(3) NULL COMMENT 'addDevice 注册成功时间',
 last_error VARCHAR(256) NULL COMMENT '最近一次注册失败原因（wecooper返回）',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_voip_device_hub(tenant_id, hub_device_id),
 KEY idx_voip_device_status(tenant_id, register_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='微信VOIP设备注册表（guard域，设备直连安卓WMPF）';

-- 用户-设备授权表：家属×中控一行；微信侧为权威，本表为小程序授权回调的自报镜像（预检/后台展示）。
CREATE TABLE IF NOT EXISTS guard_voip_auth (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 member_id BIGINT NOT NULL COMMENT '家属会员编号',
 hub_device_id BIGINT NOT NULL COMMENT '中控设备IoT平台ID',
 auth_status TINYINT NOT NULL DEFAULT 0 COMMENT '授权状态：0未授权 1已授权',
 auth_time DATETIME(3) NULL COMMENT '最近一次授权成功时间',
 cancel_time DATETIME(3) NULL COMMENT '最近一次取消授权时间',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_voip_auth_member_hub(tenant_id, member_id, hub_device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='微信VOIP用户-设备授权表（自报镜像，权威在微信侧）';

-- 通话记录表：一通一行；双端上报事件合并驱动状态机（家属member token / 中控X-Hub-Id 各报各的）。
CREATE TABLE IF NOT EXISTS guard_voip_call (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '编号（自增主键）',
 tenant_id BIGINT NOT NULL COMMENT '租户编号',
 call_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '通话业务键（服务端生成32位ASCII，对外契约）',
 member_id BIGINT NOT NULL COMMENT '家属会员编号',
 hub_device_id BIGINT NOT NULL COMMENT '中控设备IoT平台ID',
 direction TINYINT NOT NULL COMMENT '方向：1家属呼设备 2设备呼家属',
 media_type TINYINT NOT NULL DEFAULT 1 COMMENT '媒体类型：1语音（2视频预留）',
 status TINYINT NOT NULL DEFAULT 10 COMMENT '状态：10呼叫中 20已接通 30已结束 40未接听 50已拒绝 60已取消',
 start_time DATETIME(3) NOT NULL COMMENT '发起时间（主叫上报时写）',
 connect_time DATETIME(3) NULL COMMENT '接通时间（首个ANSWERED事件）',
 end_time DATETIME(3) NULL COMMENT '结束时间',
 end_reason TINYINT NULL COMMENT '结束原因：1挂断 2拒接 3取消 4超时未接 5对方忙 9异常',
 member_report_time DATETIME(3) NULL COMMENT '家属端最近上报时间（双端对账）',
 device_report_time DATETIME(3) NULL COMMENT '设备端最近上报时间（双端对账）',
 create_time DATETIME(3) NOT NULL COMMENT '创建时间',
 update_time DATETIME(3) NOT NULL COMMENT '更新时间',
 creator VARCHAR(64) NULL DEFAULT '' COMMENT '创建者',
 updater VARCHAR(64) NULL DEFAULT '' COMMENT '更新者',
 deleted BIT(1) NOT NULL DEFAULT 0 COMMENT '是否删除',
 PRIMARY KEY(id),
 UNIQUE KEY uk_voip_call_cid(tenant_id, call_id),
 KEY idx_voip_call_member(tenant_id, member_id, status, start_time),
 KEY idx_voip_call_hub(tenant_id, hub_device_id, status, start_time),
 KEY idx_voip_call_sweep(status, start_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='微信VOIP通话记录表（双端上报合并+60s兜底闭合）';
