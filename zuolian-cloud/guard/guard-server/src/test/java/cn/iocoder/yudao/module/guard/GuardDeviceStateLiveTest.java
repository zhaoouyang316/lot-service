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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 独立观察设备状态，不要求 reportId，不发送 HTTP 请求或 MQTT 指令。 */
@EnabledIfSystemProperty(named = "guard.device-state-live-test", matches = "true")
class GuardDeviceStateLiveTest {
    @Test void observeBedAndAwayStatesWithoutStartingMeasurement() throws Exception {
        Properties local = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of(System.getProperty("guard.local-config",
                "../../.guard-local.properties")), StandardCharsets.UTF_8)) { local.load(reader); }
        String device = System.getProperty("guard.monitoring.only-device", "");
        String topic = MonitoringProtocol.topic(device);
        assertThat(Arrays.stream(required(local, "guard.monitoring.device-ids").split(","))
                .map(String::trim).toList()).contains(device);
        int seconds = Integer.getInteger("guard.device-state.wait-seconds", 180);
        assertThat(seconds).isBetween(5, 1800);
        var mapper = new ObjectMapper();
        var liveStates = ConcurrentHashMap.<Integer>newKeySet();
        var retainedStates = ConcurrentHashMap.<Integer>newKeySet();
        var allStates = ConcurrentHashMap.<Integer>newKeySet();
        var invalid = new AtomicInteger();
        var otherMessages = new AtomicInteger();
        var disconnected = new java.util.concurrent.atomic.AtomicBoolean();
        var bothStates = new CountDownLatch(2);
        var client = new MqttClient(required(local, "guard.zhongwuyun.mqtt.broker-uri"),
                "gstate-" + UUID.randomUUID().toString().substring(0, 12), new MemoryPersistence());
        client.setCallback(new MqttCallback() {
            public void connectionLost(Throwable cause) {
                disconnected.set(true);
                System.out.println("Device-state connection lost; no automatic reconnect");
            }
            public void deliveryComplete(IMqttDeliveryToken token) { }
            public void messageArrived(String receivedTopic, MqttMessage message) {
                try {
                    if (message.getPayload().length > 65536) { invalid.incrementAndGet(); return; }
                    var event = mapper.readTree(message.getPayload());
                    if (!topic.equals(receivedTopic) || event == null
                            || !device.equals(event.path("deviceId").asText())) { return; }
                    if (!"DEVICE_STATE".equals(event.path("msgType").asText())) { otherMessages.incrementAndGet(); return; }
                    var payload = event.path("payload");
                    if (!payload.isObject() || !payload.path("state").isIntegralNumber()) { invalid.incrementAndGet(); return; }
                    int state = payload.path("state").asInt();
                    allStates.add(state);
                    boolean first = (message.isRetained() ? retainedStates : liveStates).add(state);
                    System.out.println("Device-state event: device=" + device + ", state=" + state
                            + ", previousState=" + payload.path("previousState").asInt(-1)
                            + ", isInitial=" + payload.path("isInitial").asText("missing")
                            + ", timestamp=" + event.path("timestamp").asLong(-1)
                            + ", retained=" + message.isRetained()
                            + ", reportIdPresent=" + !event.path("reportId").asText().isEmpty());
                    // 保留消息只用于参考，不能冒充本轮收到的两种实时状态。
                    if (first && !message.isRetained() && (state == 3 || state == 4)) { bothStates.countDown(); }
                } catch (Exception ex) { invalid.incrementAndGet(); }
            }
        });
        char[] password = required(local, "guard.zhongwuyun.mqtt.password").toCharArray();
        try {
            var options = new MqttConnectOptions();
            options.setUserName(required(local, "guard.zhongwuyun.mqtt.username"));
            options.setPassword(password); options.setCleanSession(true); options.setAutomaticReconnect(false);
            options.setConnectionTimeout(5);
            client.connect(options);
            var ack = client.subscribeWithResponse(topic, 1);
            assertThat(ack.getGrantedQos()).doesNotContain(128);
            System.out.println("Device-state subscribed: device=" + device + ", waitSeconds=" + seconds
                    + "; no start/stop/publish; ready for physical bed/away check");
            boolean both = bothStates.await(seconds, TimeUnit.SECONDS);
            System.out.println("Device-state summary: device=" + device + ", liveStates=" + liveStates
                    + ", retainedStates=" + retainedStates + ", allStates=" + allStates
                    + ", otherMessages=" + otherMessages.get() + ", invalid=" + invalid.get()
                    + ", disconnected=" + disconnected.get() + ", bothBedAndAway=" + both);
            assertThat(disconnected.get()).as("观察期间MQTT连接应保持").isFalse();
            assertThat(both).as("需收到非retained的离床state=3和在床state=4；未收到不代表设备离线").isTrue();
        } finally {
            Arrays.fill(password, '\0');
            try { if (client.isConnected()) { client.disconnectForcibly(0, 1000); } }
            finally { client.close(); }
        }
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) { throw new IllegalStateException("缺少测试配置：" + key); }
        return value;
    }
}
