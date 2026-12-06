-- [IOT-DEPLOY] Guard owner; apply to Guard's database in both deployment modes.
-- Independent of callback inbox: retain every delivery, validation failure and query attempt.
CREATE TABLE IF NOT EXISTS guard_integration_exchange_log (
    id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    direction VARCHAR(16) NOT NULL,
    operation VARCHAR(64) NOT NULL,
    http_method VARCHAR(16) NOT NULL,
    endpoint VARCHAR(512) NOT NULL,
    tenant_id BIGINT NULL,
    serial_no VARCHAR(128) NULL,
    report_id VARCHAR(128) NULL,
    request_json LONGTEXT NULL,
    response_json LONGTEXT NULL,
    http_status INT NULL,
    business_code VARCHAR(64) NULL,
    state VARCHAR(16) NOT NULL,
    error_type VARCHAR(128) NULL,
    duration_ms BIGINT NULL,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NULL,
    PRIMARY KEY (id),
    KEY idx_guard_exchange_report (report_id, started_at),
    KEY idx_guard_exchange_device (serial_no, started_at),
    KEY idx_guard_exchange_operation (operation, started_at),
    KEY idx_guard_exchange_state (state, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
