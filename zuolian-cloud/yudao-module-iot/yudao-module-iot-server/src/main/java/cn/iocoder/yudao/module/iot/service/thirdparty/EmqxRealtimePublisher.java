package cn.iocoder.yudao.module.iot.service.thirdparty;

import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 2026-11-10 demo MQTT fanout: republishes the realtime event JSON (the same payload that goes to
 * the Redis Pub/Sub channel iot:registered-device:realtime:v1) onto the EMQX topic
 * {topic-prefix}/{deviceId} (default guard/realtime/v1/{deviceId}, QoS 0, no retain — best effort
 * exactly like the Redis channel; TD history stays authoritative). Runs in PARALLEL with the legacy
 * Redis->guard->WebSocket path; the mini-program selects the transport via SHOPRO_GUARD_REALTIME_MQTT.
 * Topic family is disjoint from the Android OTA topics (thing/ota/*).
 * Test broker is anonymous; production MUST enable EMQX authentication + ACL before switching
 * (credentials via env vars / server-local CREDENTIALS.txt, never committed).
 * Connect/publish failures only warn and cool down — realtime fanout must never block history.
 */
@Slf4j
@Component
public class EmqxRealtimePublisher {
    @Value("${yudao.iot.emqx.publisher.enabled:false}")
    private boolean enabled;
    @Value("${yudao.iot.emqx.publisher.broker-uri:}")
    private String brokerUri;
    @Value("${yudao.iot.emqx.publisher.topic-prefix:guard/realtime/v1}")
    private String topicPrefix;
    /** Minimum seconds between connect attempts so a dead broker cannot stall the receive thread. */
    @Value("${yudao.iot.emqx.publisher.retry-seconds:10}")
    private int retrySeconds;

    private volatile MqttClient client;
    private final AtomicBoolean connecting = new AtomicBoolean();
    private final AtomicLong lastAttempt = new AtomicLong();

    public void publish(String deviceId, String eventJson) {
        if (!enabled || brokerUri == null || brokerUri.isBlank()) return;
        var current = connected();
        if (current == null) return;
        try {
            var message = new MqttMessage(eventJson.getBytes(StandardCharsets.UTF_8));
            message.setQos(0);
            current.publish(topicPrefix + "/" + deviceId, message);
        } catch (Exception unavailable) {
            log.warn("EMQX realtime publish unavailable; Redis fanout and history processing continue");
            reset();
        }
    }

    private MqttClient connected() {
        var current = client;
        if (current != null && current.isConnected()) return current;
        long now = System.currentTimeMillis();
        if (now - lastAttempt.get() < retrySeconds * 1000L || !connecting.compareAndSet(false, true)) return null;
        lastAttempt.set(now);
        try {
            if (current != null) close(current);
            var options = new MqttConnectOptions();
            options.setConnectionTimeout(3);
            options.setAutomaticReconnect(false); // Manual cooldown keeps receive threads predictable.
            options.setCleanSession(true);        // QoS 0 fanout needs no session state.
            var fresh = new MqttClient(brokerUri, "iot-emqx-publisher-" + UUID.randomUUID(), new MemoryPersistence());
            fresh.connect(options);
            client = fresh;
            return fresh;
        } catch (Exception failure) {
            client = null;
            log.warn("EMQX connect failed ({}): {}", brokerUri, failure.getClass().getSimpleName());
            return null;
        } finally {
            connecting.set(false);
        }
    }

    private void reset() {
        var stale = client;
        client = null;
        if (stale != null) close(stale);
    }

    private void close(MqttClient target) {
        try { target.disconnect(); } catch (Exception ignored) {}
        try { target.close(); } catch (Exception ignored) {}
    }
}
