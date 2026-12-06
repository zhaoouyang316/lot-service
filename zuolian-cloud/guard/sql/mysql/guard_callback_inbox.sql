-- MySQL 5.7 compatible. Import into the Guard-owned database before enabling callbacks.
-- 2026-11-14 表结构规范（20261114_guard_table_spec.sql）已同步进本基线 CREATE：通用字段补齐；
-- tenant_id 恒 NULL 占位（回调落箱时未解析租户，不信回调方传入，解析发生在消费侧）。
CREATE TABLE IF NOT EXISTS guard_callback_inbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_kind VARCHAR(16) NOT NULL,
    serial_no VARCHAR(128) NOT NULL,
    report_id VARCHAR(31) NOT NULL,
    payload_json TEXT NOT NULL,
    processing_state VARCHAR(32) NOT NULL,
    received_at DATETIME(3) NOT NULL,
    last_received_at DATETIME(3) NOT NULL,
    delivery_count BIGINT NOT NULL DEFAULT 1,
    tenant_id BIGINT NULL DEFAULT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    creator VARCHAR(64) NULL DEFAULT '',
    updater VARCHAR(64) NULL DEFAULT '',
    deleted BIT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guard_callback_event (event_key),
    KEY idx_guard_callback_report (report_id, serial_no),
    KEY idx_guard_callback_pending (processing_state, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
