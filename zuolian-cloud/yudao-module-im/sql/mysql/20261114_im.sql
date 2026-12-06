-- ------------------------------------------------------------------
-- IM 模块正式建表 DDL（MySQL 5.7 兼容，已在 5.7.31 语法口径核对；幂等，可重复执行）
-- owner=im-server；目标库：zuolian-cloud（测试环境 192.168.11.243:3306）
-- 来源：yudao-module-im-server/src/test/resources/sql/create_tables.sql（H2）
--       已与 17 个 DO 逐字段核对一致（2026-11-14）；
--       ImGroupMessageDO.readCount 为 @TableField(exist=false) 非持久字段，不建列
-- 纯新增，不修改任何已有表；system_users 为 H2 测试桩表，不在本文件
-- 设计：Obsidian 需求文档/小享守护/13_LiveKit通话基础设施部署与网络设计.md
-- ------------------------------------------------------------------

-- 1. 私聊消息
CREATE TABLE IF NOT EXISTS im_private_message (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    client_message_id varchar(64) DEFAULT NULL COMMENT '客户端消息编号',
    sender_id bigint NOT NULL COMMENT '发送人编号',
    receiver_id bigint NOT NULL COMMENT '接收人编号',
    type smallint NOT NULL COMMENT '消息类型',
    content varchar(8192) DEFAULT NULL COMMENT '消息内容',
    status tinyint NOT NULL COMMENT '消息状态',
    receipt_status tinyint NOT NULL DEFAULT 0 COMMENT '回执状态',
    send_time datetime NOT NULL COMMENT '发送时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_private_message_sender_client (sender_id, client_message_id, tenant_id),
    KEY idx_im_private_message_receiver (receiver_id, send_time),
    KEY idx_im_private_message_sender (sender_id, send_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 私聊消息表';

-- 2. 群聊消息
CREATE TABLE IF NOT EXISTS im_group_message (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    client_message_id varchar(64) DEFAULT NULL COMMENT '客户端消息编号',
    sender_id bigint NOT NULL COMMENT '发送人编号',
    group_id bigint NOT NULL COMMENT '群编号',
    type smallint NOT NULL COMMENT '消息类型',
    content varchar(8192) DEFAULT NULL COMMENT '消息内容',
    status tinyint NOT NULL COMMENT '消息状态',
    send_time datetime NOT NULL COMMENT '发送时间',
    receiver_user_ids text COMMENT '定向接收用户编号列表',
    at_user_ids varchar(1024) DEFAULT NULL COMMENT '@ 目标用户编号列表',
    receipt_status tinyint NOT NULL DEFAULT 0 COMMENT '回执状态',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_group_message_sender_client (sender_id, client_message_id, tenant_id),
    KEY idx_im_group_message_group (group_id, send_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 群聊消息表';

-- 3. 群信息
CREATE TABLE IF NOT EXISTS im_group (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    name varchar(64) NOT NULL COMMENT '群名称',
    owner_user_id bigint NOT NULL COMMENT '群主用户编号',
    avatar varchar(512) DEFAULT NULL COMMENT '群头像',
    notice varchar(2048) DEFAULT NULL COMMENT '群公告',
    banned bit(1) DEFAULT b'0' COMMENT '是否封禁',
    banned_reason varchar(512) DEFAULT NULL COMMENT '封禁原因',
    banned_time datetime DEFAULT NULL COMMENT '封禁时间',
    status tinyint NOT NULL COMMENT '群状态',
    dissolved_time datetime DEFAULT NULL COMMENT '解散时间',
    muted_all bit(1) DEFAULT b'0' COMMENT '是否全群禁言',
    join_approval bit(1) NOT NULL DEFAULT b'0' COMMENT '进群是否需群主/管理员审批；false 自由进群，true 需审批',
    pinned_message_ids varchar(128) DEFAULT NULL COMMENT '群置顶消息编号列表，逗号分隔',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_group_owner (owner_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 群信息表';

-- 4. 群成员
CREATE TABLE IF NOT EXISTS im_group_member (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    group_id bigint NOT NULL COMMENT '群编号',
    user_id bigint NOT NULL COMMENT '用户编号',
    display_user_name varchar(64) DEFAULT NULL COMMENT '组内显示名',
    group_remark varchar(64) DEFAULT NULL COMMENT '群备注',
    silent bit(1) DEFAULT b'0' COMMENT '是否免打扰',
    status tinyint NOT NULL COMMENT '成员状态',
    role tinyint NOT NULL DEFAULT 3 COMMENT '成员角色：1=群主 2=管理员 3=普通成员',
    join_time datetime DEFAULT NULL COMMENT '入群时间',
    add_source tinyint DEFAULT NULL COMMENT '加入来源',
    inviter_user_id bigint DEFAULT NULL COMMENT '邀请人用户编号；用户主动申请进群时为 NULL',
    quit_time datetime DEFAULT NULL COMMENT '退群时间',
    mute_end_time datetime DEFAULT NULL COMMENT '禁言到期时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_group_member (group_id, user_id, tenant_id),
    KEY idx_im_group_member_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 群成员表';

-- 5. 好友关系
CREATE TABLE IF NOT EXISTS im_friend (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    user_id bigint NOT NULL COMMENT '用户编号',
    friend_user_id bigint NOT NULL COMMENT '好友用户编号',
    silent bit(1) DEFAULT b'0' COMMENT '是否免打扰',
    display_name varchar(64) NOT NULL DEFAULT '' COMMENT '好友展示备注（仅自己可见）',
    add_source tinyint DEFAULT NULL COMMENT '添加来源',
    pinned bit(1) DEFAULT b'0' COMMENT '是否置顶联系人',
    blocked bit(1) DEFAULT b'0' COMMENT '是否拉黑',
    status tinyint NOT NULL COMMENT '好友状态',
    add_time datetime DEFAULT NULL COMMENT '添加好友时间',
    delete_time datetime DEFAULT NULL COMMENT '删除好友时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_friend (user_id, friend_user_id, tenant_id),
    KEY idx_im_friend_friend_user (friend_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 好友关系表';

-- 6. 好友申请记录
CREATE TABLE IF NOT EXISTS im_friend_request (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    from_user_id bigint NOT NULL COMMENT '发起方用户编号',
    to_user_id bigint NOT NULL COMMENT '接收方用户编号',
    handle_result tinyint NOT NULL DEFAULT 0 COMMENT '处理结果；0未处理；1同意；2拒绝',
    apply_content varchar(255) DEFAULT NULL COMMENT '申请理由',
    handle_content varchar(255) DEFAULT NULL COMMENT '处理理由',
    display_name varchar(64) DEFAULT NULL COMMENT '发起方对接收方的备注',
    add_source tinyint DEFAULT NULL COMMENT '添加来源',
    handle_time datetime DEFAULT NULL COMMENT '处理时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_friend_request (from_user_id, to_user_id, tenant_id),
    KEY idx_im_friend_request_to_user (to_user_id, handle_result)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 好友申请记录表';

-- 7. 加群申请记录
CREATE TABLE IF NOT EXISTS im_group_request (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    group_id bigint NOT NULL COMMENT '群编号',
    user_id bigint NOT NULL COMMENT '申请人/被邀请人用户编号',
    inviter_user_id bigint DEFAULT NULL COMMENT '邀请人用户编号；NULL=主动申请；非NULL=被邀请待审批',
    apply_content varchar(255) DEFAULT NULL COMMENT '申请理由',
    add_source tinyint DEFAULT NULL COMMENT '加入来源',
    handle_result tinyint NOT NULL DEFAULT 0 COMMENT '处理结果；0未处理；1同意；2拒绝',
    handle_user_id bigint DEFAULT NULL COMMENT '处理人用户编号',
    handle_content varchar(255) DEFAULT NULL COMMENT '处理理由',
    handle_time datetime DEFAULT NULL COMMENT '处理时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_group_request (group_id, user_id, tenant_id),
    KEY idx_im_group_request_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 加群申请记录表';

-- 8. 表情包
CREATE TABLE IF NOT EXISTS im_face_pack (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    name varchar(64) NOT NULL COMMENT '表情包名称',
    icon varchar(512) DEFAULT NULL COMMENT '表情包图标（面板底部 tab 显示）',
    sort int NOT NULL DEFAULT 0 COMMENT '排序',
    status tinyint NOT NULL COMMENT '状态',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 表情包表';

-- 9. 表情包项
CREATE TABLE IF NOT EXISTS im_face_pack_item (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    pack_id bigint NOT NULL COMMENT '所属表情包编号',
    url varchar(512) NOT NULL COMMENT '表情图 URL',
    name varchar(64) DEFAULT NULL COMMENT '表情名（可选；如「狗头」「捂脸」）',
    width int NOT NULL DEFAULT 0 COMMENT '渲染宽度（像素）',
    height int NOT NULL DEFAULT 0 COMMENT '渲染高度（像素）',
    sort int NOT NULL DEFAULT 0 COMMENT '排序',
    status tinyint NOT NULL COMMENT '状态',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_face_pack_item_pack (pack_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 表情包项表';

-- 10. 通话记录
CREATE TABLE IF NOT EXISTS im_rtc_call (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    room varchar(64) NOT NULL COMMENT '业务通话编号',
    conversation_type tinyint NOT NULL COMMENT '会话类型',
    media_type tinyint NOT NULL COMMENT '媒体类型',
    inviter_user_id bigint NOT NULL COMMENT '发起人用户编号',
    group_id bigint DEFAULT NULL COMMENT '群编号',
    status tinyint NOT NULL COMMENT '通话状态',
    end_reason tinyint DEFAULT NULL COMMENT '结束原因',
    start_time datetime NOT NULL COMMENT '发起时间',
    accept_time datetime DEFAULT NULL COMMENT '接通时间',
    end_time datetime DEFAULT NULL COMMENT '结束时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_rtc_call_room (room),
    KEY idx_im_rtc_call_inviter (inviter_user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 通话记录表';

-- 11. 通话参与者
CREATE TABLE IF NOT EXISTS im_rtc_participant (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    call_id bigint NOT NULL COMMENT '通话编号',
    room varchar(64) NOT NULL COMMENT '业务通话编号',
    user_id bigint NOT NULL COMMENT '参与者用户编号',
    role tinyint NOT NULL COMMENT '参与角色',
    status tinyint NOT NULL COMMENT '参与状态',
    invite_time datetime NOT NULL COMMENT '被邀请时间',
    accept_time datetime DEFAULT NULL COMMENT '接听时间',
    leave_time datetime DEFAULT NULL COMMENT '离开时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_rtc_participant_room_user (room, user_id, tenant_id),
    KEY idx_im_rtc_participant_call (call_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 通话参与者表';

-- 12. 用户私有表情
CREATE TABLE IF NOT EXISTS im_face_user_item (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    user_id bigint NOT NULL COMMENT '所属用户编号',
    url varchar(512) NOT NULL COMMENT '表情图 URL',
    name varchar(64) DEFAULT NULL COMMENT '表情名（可选）',
    width int NOT NULL DEFAULT 0 COMMENT '渲染宽度（像素）',
    height int NOT NULL DEFAULT 0 COMMENT '渲染高度（像素）',
    sort int NOT NULL DEFAULT 0 COMMENT '排序',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_face_user_item_user_url_deleted (user_id, url, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 用户私有表情表';

-- 13. 频道
CREATE TABLE IF NOT EXISTS im_channel (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    code varchar(64) NOT NULL COMMENT '频道业务码；唯一',
    name varchar(64) NOT NULL COMMENT '频道名称',
    avatar varchar(512) DEFAULT NULL COMMENT '频道头像',
    sort int NOT NULL DEFAULT 0 COMMENT '排序',
    status tinyint NOT NULL DEFAULT 0 COMMENT '状态；0 启用 1 停用',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_channel_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 频道表';

-- 14. 频道素材
CREATE TABLE IF NOT EXISTS im_channel_material (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    channel_id bigint NOT NULL COMMENT '频道编号',
    type tinyint NOT NULL COMMENT '内容类型；1 站内富文本 2 外链',
    title varchar(128) NOT NULL COMMENT '标题',
    cover_url varchar(512) DEFAULT NULL COMMENT '封面图',
    summary varchar(255) DEFAULT NULL COMMENT '摘要',
    content text COMMENT '正文；富文本 HTML',
    url varchar(512) DEFAULT NULL COMMENT '跳转链接；为空时点击在客户端内置详情页拉 content；非空则跳 url',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_channel_material_channel (channel_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 频道素材表';

-- 15. 频道消息
CREATE TABLE IF NOT EXISTS im_channel_message (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    channel_id bigint NOT NULL COMMENT '频道编号；冗余 im_channel_material.channel_id 便于检索',
    material_id bigint NOT NULL COMMENT '关联素材编号',
    type smallint NOT NULL COMMENT '消息类型',
    content varchar(8192) DEFAULT NULL COMMENT '消息内容；推送时 payload JSON 快照；不含富文本正文',
    receiver_user_ids text COMMENT '接收人编号列表；逗号分隔；为空表示全员',
    send_time datetime NOT NULL COMMENT '发送时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    KEY idx_im_channel_message_channel (channel_id, send_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 频道消息表';

-- 16. 会话读位置
CREATE TABLE IF NOT EXISTS im_conversation_read (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    user_id bigint NOT NULL COMMENT '用户编号',
    conversation_type tinyint NOT NULL COMMENT '会话类型',
    target_id bigint NOT NULL COMMENT '目标编号',
    message_id bigint NOT NULL COMMENT '最大已读消息编号',
    read_time datetime NOT NULL COMMENT '最近已读时间',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_conversation_read_user_target (user_id, conversation_type, target_id, tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 会话读位置表';

-- 17. 敏感词
CREATE TABLE IF NOT EXISTS im_sensitive_word (
    id bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
    word varchar(128) NOT NULL COMMENT '敏感词',
    status tinyint NOT NULL DEFAULT 0 COMMENT '状态；0 启用 1 停用',
    creator varchar(64) DEFAULT '' COMMENT '创建者',
    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updater varchar(64) DEFAULT '' COMMENT '更新者',
    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
    tenant_id bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_sensitive_word (word, tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='IM 敏感词表';