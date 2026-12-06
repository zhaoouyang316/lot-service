-- DESIGN DRAFT 2026-11-02. Not applied automatically. MySQL 5.7 / utf8mb4_unicode_ci.
-- Production app-api/services are to be implemented; no vendor secrets in these tables.
CREATE TABLE IF NOT EXISTS guard_measurement_binding (
 id BIGINT NOT NULL AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 owner_member_id BIGINT NOT NULL,
 subject_member_id BIGINT NOT NULL,
 iot_device_id BIGINT NOT NULL,
 connection_id BIGINT NOT NULL,
 serial_no VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 enabled TINYINT NOT NULL DEFAULT 1,
 create_time DATETIME(3) NOT NULL,
 PRIMARY KEY(id),
 UNIQUE KEY uk_binding(tenant_id,owner_member_id,subject_member_id,iot_device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guard_measurement (
 id BIGINT NOT NULL AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 owner_member_id BIGINT NOT NULL,
 subject_member_id BIGINT NOT NULL,
 binding_id BIGINT NOT NULL,
 iot_device_id BIGINT NOT NULL,
 connection_id BIGINT NOT NULL,
 serial_no VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 report_id VARCHAR(31) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 source_type VARCHAR(16) NOT NULL,
 state VARCHAR(24) NOT NULL,
 report_plan VARCHAR(24) NOT NULL DEFAULT 'SIMPLE_THEN_DETAIL',
 profile_version INT NOT NULL DEFAULT 0,
 age SMALLINT NULL,
 gender TINYINT NULL,
 height_cm DECIMAL(6,2) NULL,
 weight_kg DECIMAL(6,2) NULL,
 bmi DECIMAL(6,2) NULL,
 started_at DATETIME(3) NULL,
 ended_at DATETIME(3) NULL,
 last_vital_at DATETIME(3) NULL,
 create_time DATETIME(3) NOT NULL,
 update_time DATETIME(3) NOT NULL,
 PRIMARY KEY(id),
 UNIQUE KEY uk_measurement_report(report_id),
 KEY idx_measurement_owner(tenant_id,owner_member_id,create_time),
 KEY idx_measurement_device(tenant_id,iot_device_id,state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guard_measurement_upload (
 measurement_id BIGINT NOT NULL,
 tenant_id BIGINT NOT NULL,
 heart_data JSON NOT NULL,
 sample_count INT NOT NULL,
 frq TINYINT NOT NULL DEFAULT 0,
 sampled_at DATETIME(3) NULL,
 payload_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 create_time DATETIME(3) NOT NULL,
 PRIMARY KEY(measurement_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guard_measurement_report (
 id BIGINT NOT NULL AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 measurement_id BIGINT NOT NULL,
 report_kind VARCHAR(16) NOT NULL,
 profile_version INT NOT NULL DEFAULT 0,
 state VARCHAR(24) NOT NULL,
 raw_response JSON NULL,
 report_data JSON NULL,
 payload_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 report_url VARCHAR(2048) NULL,
 average_heart_rate DECIMAL(10,3) NULL,
 average_breath_rate DECIMAL(10,3) NULL,
 ready_at DATETIME(3) NULL,
 update_time DATETIME(3) NOT NULL,
 PRIMARY KEY(id),
 UNIQUE KEY uk_report_variant(tenant_id,measurement_id,report_kind,profile_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guard_measurement_command (
 id BIGINT NOT NULL AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 member_id BIGINT NOT NULL,
 command_kind VARCHAR(16) NOT NULL,
 request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_json JSON NULL,
 measurement_id BIGINT NULL,
 state VARCHAR(24) NOT NULL,
 response_json JSON NULL,
 error_code VARCHAR(64) NULL,
 attempt_count INT NOT NULL DEFAULT 0,
 create_time DATETIME(3) NOT NULL,
 update_time DATETIME(3) NOT NULL,
 PRIMARY KEY(id),
 UNIQUE KEY uk_command_request(tenant_id,member_id,command_kind,request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guard_measurement_report_job (
 id BIGINT NOT NULL AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 measurement_id BIGINT NOT NULL,
 report_kind VARCHAR(16) NOT NULL,
 profile_version INT NOT NULL DEFAULT 0,
 state VARCHAR(24) NOT NULL,
 attempt_count INT NOT NULL DEFAULT 0,
 next_run_at DATETIME(3) NOT NULL,
 lease_owner VARCHAR(64) NULL,
 lease_until DATETIME(3) NULL,
 last_error_code VARCHAR(64) NULL,
 create_time DATETIME(3) NOT NULL,
 update_time DATETIME(3) NOT NULL,
 PRIMARY KEY(id),
 UNIQUE KEY uk_report_job(tenant_id,measurement_id,report_kind,profile_version),
 KEY idx_report_job_due(state,next_run_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- One physical DEVICE command task at a time. Never free an UNKNOWN slot by TTL alone.
CREATE TABLE IF NOT EXISTS guard_measurement_device_slot (
 tenant_id BIGINT NOT NULL,
 iot_device_id BIGINT NOT NULL,
 measurement_id BIGINT NOT NULL,
 create_time DATETIME(3) NOT NULL,
 PRIMARY KEY(tenant_id,iot_device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
