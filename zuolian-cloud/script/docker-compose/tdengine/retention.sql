-- [IOT-DEPLOY] Run against the TDengine instance shared by integrated or standalone IoT.
CREATE DATABASE IF NOT EXISTS ruoyi_vue_pro PRECISION 'ms' DURATION 10d KEEP 180d;
ALTER DATABASE ruoyi_vue_pro KEEP 180d;

CREATE TABLE IF NOT EXISTS ruoyi_vue_pro.iot_third_party_mqtt_raw (
    ts TIMESTAMP,
    message_id VARCHAR(32) COMPOSITE KEY,
    tenant_id BIGINT,
    connection_id BIGINT,
    device_id BIGINT,
    mqtt_topic VARCHAR(512),
    raw_payload BLOB
);
