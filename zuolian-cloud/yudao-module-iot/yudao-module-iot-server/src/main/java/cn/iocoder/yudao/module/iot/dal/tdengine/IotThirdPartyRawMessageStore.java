package cn.iocoder.yudao.module.iot.dal.tdengine;

import cn.iocoder.yudao.module.iot.framework.storage.config.IotStorageProperties;
import cn.iocoder.yudao.module.iot.framework.tdengine.core.annotation.TDengineDS;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/** [IOT-DEPLOY] Stores original MQTT packets in the IoT TDengine datasource in both deployment modes. */
@Repository
@TDengineDS
@ConditionalOnProperty(prefix = IotStorageProperties.PREFIX, name = "type", havingValue = "tdengine", matchIfMissing = true)
public class IotThirdPartyRawMessageStore {

    private final JdbcTemplate jdbc;

    public IotThirdPartyRawMessageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long tenantId, long connectionId, long deviceId, String topic, byte[] payload) {
        jdbc.update("""
                INSERT INTO iot_third_party_mqtt_raw
                    (ts, message_id, tenant_id, connection_id, device_id, mqtt_topic, raw_payload)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, statement -> {
            statement.setLong(1, System.currentTimeMillis());
            statement.setString(2, UUID.randomUUID().toString().replace("-", ""));
            statement.setLong(3, tenantId);
            statement.setLong(4, connectionId);
            statement.setLong(5, deviceId);
            statement.setString(6, topic);
            statement.setBytes(7, payload);
        });
    }
}
