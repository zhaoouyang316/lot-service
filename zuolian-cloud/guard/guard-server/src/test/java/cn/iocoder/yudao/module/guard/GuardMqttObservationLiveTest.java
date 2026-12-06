package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 独立的精确设备观察列表，不将 MQTT deviceId 当作 HTTP serialNo，不发送设备指令。 */
@EnabledIfSystemProperty(named = "guard.mqtt-observation-live-test", matches = "true")
class GuardMqttObservationLiveTest {
    @Test void observeExplicitDevicesWithoutCommands() throws Exception {
        var local = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of(System.getProperty("guard.local-config",
                "../../.guard-local.properties")), StandardCharsets.UTF_8)) { local.load(reader); }
        var devices = Arrays.stream(required(local, "guard.observation.device-ids").split(","))
                .map(String::trim).distinct().toList();
        assertThat(devices.size()).isBetween(1, 2);
        var deviceByTopic = new LinkedHashMap<String, String>();
        devices.forEach(device -> deviceByTopic.put(MonitoringProtocol.topic(device), device));
        int seconds = Integer.getInteger("guard.observation.wait-seconds", 180);
        assertThat(seconds).isBetween(5, 1800);
        var counts = new ConcurrentHashMap<String, ConcurrentHashMap<String, AtomicInteger>>();
        var states = new ConcurrentHashMap<String, Set<Integer>>();
        var liveDevices = ConcurrentHashMap.<String>newKeySet();
        var invalid = new AtomicInteger();
        var disconnected = new AtomicBoolean();
        var mapper = new ObjectMapper();
        var client = new MqttClient(required(local, "guard.zhongwuyun.mqtt.broker-uri"),
                "gobs-" + UUID.randomUUID().toString().substring(0, 12), new MemoryPersistence());
        client.setCallback(new MqttCallback() {
            public void deliveryComplete(IMqttDeliveryToken token) { }
            public void connectionLost(Throwable cause) {
                disconnected.set(true);
                System.out.println("Observation connection lost; no automatic reconnect");
            }
            public void messageArrived(String topic, MqttMessage message) {
                try {
                    String device = deviceByTopic.get(topic);
                    if (device == null) { return; }
                    if (message.getPayload().length > 65536) { invalid.incrementAndGet(); return; }
                    var event = mapper.readTree(message.getPayload());
                    if (event == null || !device.equals(event.path("deviceId").asText())) { invalid.incrementAndGet(); return; }
                    String type = event.path("msgType").asText();
                    if (!Set.of("VITAL_DATA", "DEVICE_STATE", "COMPLETE_NOTICE", "REPORT_DATA", "ERROR_NOTICE").contains(type)) {
                        type = "OTHER";
                    }
                    int count = counts.computeIfAbsent(device, ignored -> new ConcurrentHashMap<>())
                            .computeIfAbsent(type, ignored -> new AtomicInteger()).incrementAndGet();
                    if (!message.isRetained()) { liveDevices.add(device); }
                    var payload = event.path("payload");
                    if ("DEVICE_STATE".equals(type) && payload.path("state").isIntegralNumber()) {
                        states.computeIfAbsent(device, ignored -> ConcurrentHashMap.newKeySet()).add(payload.path("state").asInt());
                    }
                    if (count <= 3 || "DEVICE_STATE".equals(type)) {
                        System.out.println("Observation event: device=" + device + ", type=" + type
                                + ", retained=" + message.isRetained() + ", timestamp=" + event.path("timestamp").asLong(-1)
                                + ", reportIdPresent=" + !event.path("reportId").asText().isEmpty());
                        if ("VITAL_DATA".equals(type)) {
                            System.out.println("Observation vital: device=" + device + ", heartRate=" + payload.path("heartRate").asDouble(-1)
                                    + ", breathRate=" + payload.path("breathRate").asDouble(-1)
                                    + ", progress=" + payload.path("progress").asDouble(-1));
                        } else if ("DEVICE_STATE".equals(type)) {
                            System.out.println("Observation state: device=" + device + ", state=" + payload.path("state").asInt(-1)
                                    + ", previousState=" + payload.path("previousState").asInt(-1)
                                    + ", isInitial=" + payload.path("isInitial").asText("missing"));
                        } else if ("ERROR_NOTICE".equals(type)) {
                            System.out.println("Observation error: device=" + device + ", errCode=" + payload.path("errCode").asInt(-1));
                        }
                    }
                } catch (Exception ex) { invalid.incrementAndGet(); }
            }
        });
        char[] password = required(local, "guard.zhongwuyun.mqtt.password").toCharArray();
        try {
            var options = new MqttConnectOptions();
            options.setUserName(required(local, "guard.zhongwuyun.mqtt.username")); options.setPassword(password);
            options.setCleanSession(true); options.setAutomaticReconnect(false); options.setConnectionTimeout(5);
            client.connect(options);
            for (var entry : deviceByTopic.entrySet()) {
                assertThat(client.subscribeWithResponse(entry.getKey(), 1).getGrantedQos()).doesNotContain(128);
                System.out.println("Observation subscribed: device=" + entry.getValue() + ", seconds=" + seconds + "; no commands");
            }
            new CountDownLatch(1).await(seconds, TimeUnit.SECONDS);
            for (String device : devices) {
                System.out.println("Observation summary: device=" + device + ", counts=" + counts.getOrDefault(device, new ConcurrentHashMap<>())
                        + ", states=" + states.getOrDefault(device, Set.of()) + ", liveData=" + liveDevices.contains(device));
            }
            System.out.println("Observation transport: invalid=" + invalid.get() + ", disconnected=" + disconnected.get());
            assertThat(disconnected.get()).isFalse();
            assertThat(liveDevices).as("全部指定设备应收到非retained消息；未收到不能推断离线").containsAll(devices);
        } finally {
            Arrays.fill(password, '\0');
            try { if (client.isConnected()) { client.disconnectForcibly(0, 1000); } }
            finally { client.close(); }
        }
    }
    private static String required(Properties local, String key) {
        String value = local.getProperty(key);
        if (value == null || value.isBlank()) { throw new IllegalStateException("缺少测试配置：" + key); }
        return value;
    }
}
