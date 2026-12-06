package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.Reader;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;

/** 显式手动执行；观察模式不发指令，普通模式发送一次 start；不自动重试，不发 stop。 */
@EnabledIfSystemProperty(named = "guard.monitoring-live-test", matches = "true")
class GuardMonitoringLiveTest {
    @Test void subscribeThenStartAndReceiveVitalData() throws Exception {
        Properties local = new Properties();
        Path file = Path.of(System.getProperty("guard.local-config", "../../.guard-local.properties"));
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { local.load(reader); }
        String[] serials = required(local, "guard.monitoring.serial-nos").split(",");
        String[] devices = required(local, "guard.monitoring.device-ids").split(",");
        assertThat(devices.length).as("serialNo 和 deviceId 逐一对应").isEqualTo(serials.length);
        assertThat(serials.length).as("本次只允许指定的一至两台测试设备").isBetween(1, 2);
        assertThat(local.getProperty("guard.monitoring.signing-hypothesis")).isEqualTo("HMAC_SHA256_FIXED_PREFIX");
        URI base = URI.create(required(local, "guard.zhongwuyun.http.base-url"));
        assertThat(Set.of("https", "http")).contains(base.getScheme());
        if ("http".equals(base.getScheme())) {
            assertThat(local.getProperty("guard.zhongwuyun.http.allow-insecure-http")).isEqualTo("true");
        }
        var mapper = new ObjectMapper();
        var reports = new LinkedHashMap<String, String>();
        var serialByDevice = new LinkedHashMap<String, String>();
        boolean observeExisting = Boolean.getBoolean("guard.monitoring.observe-existing");
        for (int i = 0; i < devices.length; i++) {
            devices[i] = devices[i].trim(); serials[i] = serials[i].trim();
            MonitoringProtocol.topic(devices[i]);
            assertThat(serials[i]).isNotBlank();
            String only = System.getProperty("guard.monitoring.only-device");
            if (only != null && !only.equals(devices[i])) { continue; }
            String report = observeExisting ? System.getProperty("guard.monitoring.report-id." + devices[i])
                    : "G" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
            assertThat(report).as("观察既有检测需要显式提供该设备 reportId").isNotBlank().matches("[A-Za-z0-9_-]{1,31}");
            reports.put(devices[i], report);
            serialByDevice.put(devices[i], serials[i]);
        }
        assertThat(reports).as("必须选择已配置的测试设备").isNotEmpty();
        var signer = new TrialZhongwuyunSigner(required(local, "guard.zhongwuyun.http.app-key"),
                required(local, "guard.zhongwuyun.http.app-secret"), Clock.systemUTC(),
                () -> UUID.randomUUID().toString().replace("-", ""));
        var client = new MqttClient(required(local, "guard.zhongwuyun.mqtt.broker-uri"),
                "gmon-" + UUID.randomUUID().toString().substring(0, 12), new MemoryPersistence());
        var firstVitals = new ConcurrentHashMap<String, JsonNode>();
        var messageCounts = new ConcurrentHashMap<String, AtomicInteger>();
        var invalidCount = new AtomicInteger();
        var latch = new CountDownLatch(reports.size());
        boolean awaitCompletion = Boolean.getBoolean("guard.monitoring.await-completion");
        var completeDevices = ConcurrentHashMap.<String>newKeySet();
        var reportDevices = ConcurrentHashMap.<String>newKeySet();
        var completed = new CountDownLatch(reports.size() * 2);
        client.setCallback(new MqttCallback() {
            public void connectionLost(Throwable cause) { System.out.println("Monitoring MQTT connection lost; no automatic reconnect"); }
            public void deliveryComplete(IMqttDeliveryToken token) { }
            public void messageArrived(String topic, MqttMessage message) {
                try {
                    if (message.getPayload().length > 65536) { invalidCount.incrementAndGet(); return; }
                    JsonNode event = mapper.readTree(message.getPayload());
                    String device = event.path("deviceId").asText();
                    if (!reports.containsKey(device) || !MonitoringProtocol.topic(device).equals(topic)) { return; }
                    int count = messageCounts.computeIfAbsent(device, ignored -> new AtomicInteger()).incrementAndGet();
                    if (count <= 3) {
                        System.out.println("Monitoring event: device=" + device + ", type=" + event.path("msgType").asText());
                        if ("DEVICE_STATE".equals(event.path("msgType").asText())) {
                            System.out.println("Monitoring device state: device=" + device + ", state="
                                    + event.path("payload").path("state").asInt(-1));
                        }
                    }
                    for (String type : List.of("COMPLETE_NOTICE", "REPORT_DATA", "ERROR_NOTICE")) {
                        if (!MonitoringProtocol.isCurrentEvent(topic, device, reports.get(device), type, event)) { continue; }
                        boolean first = switch (type) {
                            case "COMPLETE_NOTICE" -> completeDevices.add(device);
                            case "REPORT_DATA" -> reportDevices.add(device);
                            default -> false;
                        };
                        if (first) {
                            System.out.println("Monitoring lifecycle: device=" + device + ", reportId=" + reports.get(device)
                                    + ", type=" + type + ", retained=" + message.isRetained());
                            completed.countDown();
                        } else if ("ERROR_NOTICE".equals(type)) {
                            int errorCode = event.path("payload").path("errCode").asInt(-1);
                            String meaning = switch (errorCode) {
                                case 1002 -> "有效数据过少（文档描述）";
                                case 1003 -> "体动过强（文档描述）";
                                default -> "未识别，需供应商确认";
                            };
                            System.out.println("Monitoring error notice: device=" + device + ", reportId=" + reports.get(device)
                                    + ", errCode=" + errorCode + ", meaning=" + meaning
                                    + "; inspect device and supplier status; no automatic restart");
                        }
                    }
                    if (MonitoringProtocol.isCurrentVital(topic, device, reports.get(device), event)
                            && firstVitals.putIfAbsent(device, event.path("payload").deepCopy()) == null) {
                        System.out.println("Monitoring VITAL_DATA: device=" + device + ", reportId=" + reports.get(device)
                                + ", heartRate=" + event.path("payload").path("heartRate")
                                + ", breathRate=" + event.path("payload").path("breathRate")
                                + ", progress=" + event.path("payload").path("progress"));
                        latch.countDown();
                    }
                } catch (Exception ex) { invalidCount.incrementAndGet(); }
            }
        });
        char[] password = required(local, "guard.zhongwuyun.mqtt.password").toCharArray();
        try {
            var options = new MqttConnectOptions();
            options.setUserName(required(local, "guard.zhongwuyun.mqtt.username")); options.setPassword(password);
            options.setCleanSession(true); options.setAutomaticReconnect(false); options.setConnectionTimeout(5);
            client.connect(options);
            for (String device : reports.keySet()) {
                var ack = client.subscribeWithResponse(MonitoringProtocol.topic(device), 0);
                assertThat(ack.getGrantedQos()).as("设备 Topic SUBACK，128 代表订阅被拒绝").doesNotContain(128);
                System.out.println("Monitoring subscribed: " + MonitoringProtocol.topic(device));
            }
            var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NEVER).build();
            String path = "/openapi/v2/monitoring/start";
            for (var entry : reports.entrySet()) {
                if (observeExisting) { continue; } // 不续发 start，避免打断当前任务。
                String device = entry.getKey();
                byte[] body = mapper.writeValueAsBytes(Map.of("serialNo", serialByDevice.get(device), "reportId", entry.getValue()));
                var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json");
                var signedHeaders = signer.sign("POST", path, body);
                signedHeaders.forEach(request::header);
                HttpResponse<String> response = http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                JsonNode result;
                try { result = mapper.readTree(response.body()); }
                catch (Exception ex) { throw new AssertionError("启动响应非 JSON：HTTP=" + response.statusCode() + "；未重试"); }
                assertThat(result).as("启动响应必须包含 JSON 对象").isNotNull();
                String detail = result.path("message").asText(result.path("msg").asText(""));
                detail = detail.replace(required(local, "guard.zhongwuyun.http.app-secret"), "<redacted>");
                for (String value : signedHeaders.values()) { detail = detail.replace(value, "<redacted>"); }
                detail = detail.replaceAll("[\\r\\n\\t]", " ");
                if (detail.length() > 200) { detail = detail.substring(0, 200); }
                System.out.println("Monitoring start: device=" + device + ", reportId=" + entry.getValue()
                        + ", HTTP=" + response.statusCode() + ", code=" + result.path("code").asText()
                        + ", flag=" + result.path("flag").asBoolean() + ", status=" + result.path("data").path("status").asInt(-1)
                        + ", message=" + detail);
                assertThat(response.statusCode()).as("启动 HTTP 响应").isBetween(200, 299);
                assertThat(MonitoringProtocol.startAccepted(result, entry.getValue()))
                        .withFailMessage("设备 %s 启动未确认：code=%s，message=%s；停止后续请求且不重试", device, result.path("code").asText(), detail)
                        .isTrue();
            }
            int waitSeconds = Integer.parseInt(local.getProperty("guard.monitoring.wait-seconds", "30"));
            assertThat(waitSeconds).isBetween(5, 60);
            boolean received = latch.await(waitSeconds, TimeUnit.SECONDS);
            System.out.println("Monitoring summary: vitalDevices=" + firstVitals.keySet() + ", invalidPackets=" + invalidCount.get());
            if (observeExisting) {
                System.out.println("Monitoring observation summary: COMPLETE_NOTICE=" + completeDevices
                        + ", REPORT_DATA=" + reportDevices + "; no start/stop sent; absence is not proof of offline");
            }
            assertThat(received).as("未收到全部指定设备本次 reportId 的 VITAL_DATA，请确认设备、标识映射和采集状态").isTrue();
            if (awaitCompletion) {
                int completionSeconds = Integer.getInteger("guard.monitoring.completion-wait-seconds", 300);
                assertThat(completionSeconds).isBetween(5, 1800);
                boolean finished = completed.await(completionSeconds, TimeUnit.SECONDS);
                System.out.println("Monitoring lifecycle summary: COMPLETE_NOTICE=" + completeDevices
                        + ", REPORT_DATA=" + reportDevices + ", HTTP callbacks=NOT_VERIFIED");
                assertThat(finished).as("未收到全部设备的 COMPLETE_NOTICE 和 REPORT_DATA；不可用 stop 或查询报告冒充完成通知").isTrue();
            }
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
