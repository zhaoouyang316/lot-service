package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;
import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import cn.iocoder.yudao.module.iot.core.messagebus.core.redis.IotRedisMessageBus;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.yaml.snakeyaml.Yaml;

import java.io.Reader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 显式试点：自动补物模型/同步表，订阅供应商真实数据，经现有Redis总线进入IoT业务处理，验证最新值和历史。
 * 管理操作使用现有授权API；只向测试配置的Redis发送已绑定设备的消息，不增加免登录上报接口。
 */
@EnabledIfSystemProperty(named = "guard.iot-bridge-live-test", matches = "true")
class GuardIotBridgeLiveTest {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private URI admin;
    private String accessToken;
    private String tenant;

    @Test void automaticallyProvisionModelAndBridgeRealVitalMessages() throws Exception {
        admin = URI.create(System.getProperty("guard.iot.base-url", "http://127.0.0.1:48080"));
        assertThat(admin.getHost()).as("试验管理调用只允许本机").isIn("127.0.0.1", "localhost");
        assertThat(admin.getUserInfo()).isNull();
        accessToken = System.getProperty("guard.iot.access-token");
        assertThat(accessToken).as("显式提供本机测试环境的管理身份，不自动绕过登录").isNotBlank();
        tenant = System.getProperty("guard.iot.tenant-id", "1");
        String productKey = System.getProperty("guard.iot.product-key");
        assertThat(productKey).isNotBlank();
        Properties local = new Properties();
        try (Reader r = Files.newBufferedReader(Path.of(System.getProperty("guard.local-config")), StandardCharsets.UTF_8)) { local.load(r); }
        String device = required(local, "guard.monitoring.device-ids");
        String serial = required(local, "guard.monitoring.serial-nos");
        assertThat(device).as("本轮仅一台显式测试设备").doesNotContain(",");
        assertThat(serial).doesNotContain(",");
        JsonNode product = call("GET", "/admin-api/iot/product/get-by-key?productKey=" + encode(productKey), null);
        assertThat(product.isObject()).isTrue();
        long productId = product.path("id").asLong();
        assertThat(productId).isPositive();
        JsonNode devices = call("GET", "/admin-api/iot/device/page?pageNo=1&pageSize=100&productId=" + productId
                + "&deviceName=" + encode(device), null);
        List<JsonNode> matches = new ArrayList<>();
        devices.path("list").forEach(x -> { if (device.equals(x.path("deviceName").asText())) { matches.add(x); } });
        assertThat(matches).as("必须使用指定产品下已存在的唯一设备").hasSize(1);
        long deviceId = matches.get(0).path("id").asLong();
        ZhongwuyunIotAdapter adapter = new ZhongwuyunIotAdapter();
        ensureModel(product, productKey, adapter);
        if (Boolean.getBoolean("guard.iot.setup-only")) {
            System.out.println("Setup-only complete; no monitoring command or IoT sample sent");
            return;
        }
        String begin = LocalDateTime.now().minusSeconds(5).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String report;
        if (Boolean.getBoolean("guard.iot.start-monitoring")) {
            report = "G" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        } else {
            report = System.getProperty("guard.iot.report-id");
            assertThat(report).as("不重新启动时必须指定现有reportId").isNotBlank();
        }
        final String currentReport = report;
        var queue = new ArrayBlockingQueue<ZhongwuyunIotAdapter.Observation>(100);
        var sourceIds = ConcurrentHashMap.<String>newKeySet();
        var mqtt = new MqttClient(required(local, "guard.zhongwuyun.mqtt.broker-uri"),
                "giot-" + UUID.randomUUID().toString().substring(0, 12), new MemoryPersistence());
        var connection = redisConnection();
        var redis = new StringRedisTemplate(connection);
        var bus = new IotRedisMessageBus(redis);
        char[] password = required(local, "guard.zhongwuyun.mqtt.password").toCharArray();
        try {
            mqtt.setCallback(new MqttCallback() {
                public void connectionLost(Throwable cause) { System.out.println("Bridge test MQTT disconnected; no automatic restart"); }
                public void deliveryComplete(IMqttDeliveryToken token) { }
                public void messageArrived(String topic, MqttMessage message) {
                    if (message.isRetained()) { return; }
                    try {
                        var value = adapter.convert(topic, device, message.getPayload());
                        if (value.isPresent() && currentReport.equals(value.get().reportId())
                                && value.get().properties().containsKey("heartRate") && value.get().properties().containsKey("breathRate")) {
                            String key = value.get().sourceTimestamp() + ":" + new TreeMap<>(value.get().properties());
                            if (sourceIds.add(key)) { queue.offer(value.get()); }
                        }
                    } catch (Exception ignored) { /* 无效/非本轮消息不进入可信IoT总线 */ }
                }
            });
            var options = new MqttConnectOptions();
            options.setUserName(required(local, "guard.zhongwuyun.mqtt.username")); options.setPassword(password);
            options.setCleanSession(true); options.setAutomaticReconnect(false); options.setConnectionTimeout(5);
            mqtt.connect(options); mqtt.subscribe(MonitoringProtocol.topic(device), 1);
            System.out.println("Bridge subscribed: device=" + device + ", IoT device=" + deviceId + ", reportId=" + report);
            if (Boolean.getBoolean("guard.iot.start-monitoring")) { start(local, serial, report); }
            var received = new ArrayList<ZhongwuyunIotAdapter.Observation>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (received.size() < 3 && System.nanoTime() < deadline) {
                var sample = queue.poll(2, TimeUnit.SECONDS);
                if (sample == null) { continue; }
                // 空serverId表示本轮只接收上报，不制造虚假的下行网关连接或发送设备命令。
                var message = IotDeviceMessage.requestOf(deviceId, Long.parseLong(tenant), "", "thing.property.post", sample.properties());
                String key = device + ":" + report + ":" + sample.sourceTimestamp() + ":" + new TreeMap<>(sample.properties());
                message.setId("zw-" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(key.getBytes(StandardCharsets.UTF_8))).substring(0, 32));
                message.setRequestId(message.getId());
                bus.post(IotDeviceMessage.MESSAGE_BUS_DEVICE_MESSAGE_TOPIC, message);
                received.add(sample);
                System.out.println("Bridged sample " + received.size() + ": heartRate=" + sample.properties().get("heartRate")
                        + ", breathRate=" + sample.properties().get("breathRate"));
            }
            assertThat(received).as("本轮设备的三条不同实时样本").hasSize(3);
            verifyPersistence(deviceId, report, begin, received.get(received.size() - 1));
        } finally {
            Arrays.fill(password, '\0');
            try { if (mqtt.isConnected()) { mqtt.disconnectForcibly(0, 1000); } } finally { mqtt.close(); }
            bus.destroy(); connection.destroy();
        }
    }

    private void ensureModel(JsonNode product, String productKey, ZhongwuyunIotAdapter adapter) throws Exception {
        long id = product.path("id").asLong();
        var category = call("GET", "/admin-api/iot/product-category/get?id=" + product.path("categoryId").asLong(), null);
        var template = cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum
                .forCategory(category.path("name").asText()).orElseThrow(() -> new IllegalStateException("请先选择已配置模板的产品分类"));
        Map<String, JsonNode> existing = new HashMap<>();
        call("GET", "/admin-api/iot/thing-model/list?productId=" + id, null)
                .forEach(x -> existing.put(x.path("identifier").asText(), x));
        // 先校验所有已有字段，避免发现冲突前部分新增；不改名、不覆盖旧类型、不删除历史。
        for (var definition : template.definitions()) {
            JsonNode old = existing.get(definition.get("identifier"));
            if (old != null) {
                assertThat(old.path("type").asInt()).isEqualTo(1);
                JsonNode expected = json.valueToTree(definition.get("property"));
                assertThat(old.path("property").path("dataType")).isEqualTo(expected.path("dataType"));
                assertThat(old.path("property").path("accessMode").asText()).isEqualTo("r");
                for (String spec : List.of("dataSpecs", "dataSpecsList")) {
                    if (expected.has(spec)) { compatible(old.path("property").path(spec), expected.path(spec)); }
                }
            }
        }
        int created = 0;
        for (var definition : template.definitions()) {
            if (existing.containsKey(definition.get("identifier"))) { continue; }
            assertThat(product.path("status").asInt()).as("已发布产品缺字段时停止，不能自动撤销发布").isZero();
            var body = new LinkedHashMap<>(definition); body.put("productId", id); body.put("productKey", productKey);
            call("POST", "/admin-api/iot/thing-model/create", body); created++;
        }
        // 发布会同步时序DDL；DDL失败不开始采集。已发布的重复执行只做同步，不再次建重复模型。
        if (product.path("status").asInt() == 0) { call("PUT", "/admin-api/iot/product/update-status?id=" + id + "&status=1", null); }
        else { call("POST", "/admin-api/iot/product/sync-property-table?id=" + id, null); }
        System.out.println("Auto model ready: product=" + id + ", created=" + created + ", template=" + template.version());
    }

    @SuppressWarnings("unchecked")
    private LettuceConnectionFactory redisConnection() throws Exception {
        Path file = Path.of(System.getProperty("guard.iot.application-config", "../../yudao-server/src/main/resources/application-local.yaml"));
        Map<String, Object> settings = null;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            for (Object doc : new Yaml().loadAll(reader)) {
                if (!(doc instanceof Map<?, ?> m) || !(m.get("spring") instanceof Map<?, ?> spring)
                        || !(spring.get("data") instanceof Map<?, ?> data) || !(data.get("redis") instanceof Map<?, ?> value)) { continue; }
                settings = (Map<String, Object>) value;
            }
        }
        assertThat(settings).as("从当前单体配置读取同一Redis环境").isNotNull();
        var config = new RedisStandaloneConfiguration(settings.get("host").toString(), ((Number)settings.get("port")).intValue());
        config.setDatabase(((Number)settings.getOrDefault("database", 0)).intValue());
        if (settings.get("password") != null) { config.setPassword(settings.get("password").toString()); }
        var factory = new LettuceConnectionFactory(config); factory.afterPropertiesSet(); factory.start(); return factory;
    }

    private void start(Properties local, String serial, String report) throws Exception {
        assertThat(local.getProperty("guard.monitoring.signing-hypothesis")).isEqualTo("HMAC_SHA256_FIXED_PREFIX");
        URI base = URI.create(required(local, "guard.zhongwuyun.http.base-url"));
        if ("http".equals(base.getScheme())) { assertThat(local.getProperty("guard.zhongwuyun.http.allow-insecure-http")).isEqualTo("true"); }
        String path = "/openapi/v2/monitoring/start";
        byte[] body = json.writeValueAsBytes(Map.of("serialNo", serial, "reportId", report));
        var signer = new TrialZhongwuyunSigner(required(local, "guard.zhongwuyun.http.app-key"),
                required(local, "guard.zhongwuyun.http.app-secret"), Clock.systemUTC(), () -> UUID.randomUUID().toString().replace("-", ""));
        var req = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json");
        signer.sign("POST", path, body).forEach(req::header);
        var response = http.send(req.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(MonitoringProtocol.startAccepted(json.readTree(response.body()), report)).as("只发送一次start，不自动重试").isTrue();
        System.out.println("Vendor monitoring started: reportId=" + report);
    }

    private void verifyPersistence(long deviceId, String report, String begin, ZhongwuyunIotAdapter.Observation last) throws Exception {
        boolean saved = false;
        for (int i = 0; i < 20; i++) {
            JsonNode latest = call("GET", "/admin-api/iot/device/property/get-latest?deviceId=" + deviceId, null);
            Map<String, JsonNode> values = new HashMap<>(); latest.forEach(x -> values.put(x.path("identifier").asText(), x.path("value")));
            if (values.containsKey("reportId") && report.equals(values.get("reportId").asText())
                    && values.containsKey("sourceTimestamp") && Long.toString(last.sourceTimestamp()).equals(values.get("sourceTimestamp").asText())) {
                assertThat(values.get("heartRate").asDouble()).isEqualTo((Double) last.properties().get("heartRate"));
                assertThat(values.get("breathRate").asDouble()).isEqualTo((Double) last.properties().get("breathRate")); saved = true; break;
            }
            Thread.sleep(500);
        }
        assertThat(saved).as("Redis最新属性与本轮最后一条真实样本一致").isTrue();
        String end = LocalDateTime.now().plusSeconds(5).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        for (String identifier : List.of("heartRate", "breathRate", "reportId")) {
            JsonNode rows = call("GET", "/admin-api/iot/device/property/history-list?deviceId=" + deviceId + "&identifier=" + identifier
                    + "&times=" + encode(begin) + "&times=" + encode(end), null);
            assertThat(rows.isArray()).isTrue(); assertThat(rows.size()).isGreaterThanOrEqualTo(3);
            if (identifier.equals("reportId")) { assertThat(rows.findValuesAsText("value")).contains(report); }
            System.out.println("TDengine history verified: identifier=" + identifier + ", rows=" + rows.size());
        }
    }

    private JsonNode call(String method, String path, Object body) throws Exception {
        var request = HttpRequest.newBuilder(admin.resolve(path)).timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + accessToken).header("tenant-id", tenant);
        if (body != null) { request.header("Content-Type", "application/json"); }
        var response = http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(method + " " + path.split("\\?")[0]).isEqualTo(200);
        JsonNode result = json.readTree(response.body());
        assertThat(result.path("code").asInt(-1)).withFailMessage("API %s失败：code=%s msg=%s", path.split("\\?")[0],
                result.path("code").asText(), result.path("msg").asText()).isZero();
        return result.path("data");
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static void compatible(JsonNode actual, JsonNode expected) {
        // 框架共用 Numeric / BoolOrEnum 子类，Jackson 会将其嵌套类型标签规范化为 int / bool；
        // 属性实际类型已在外层严格校验，此处比较范围、单位和枚举值等有效约束。
        if (expected.isObject()) { expected.fields().forEachRemaining(x -> {
            if (!"dataType".equals(x.getKey())) { compatible(actual.path(x.getKey()), x.getValue()); }
        }); }
        else if (expected.isArray()) {
            assertThat(actual.size()).isEqualTo(expected.size());
            for (int i = 0; i < expected.size(); i++) { compatible(actual.path(i), expected.path(i)); }
        } else { assertThat(actual).as("已存在物模型规范必须与模板兼容，不自动覆盖").isEqualTo(expected); }
    }
    private static String required(Properties p, String key) {
        String value = p.getProperty(key); if (value == null || value.isBlank()) { throw new IllegalStateException("缺少私有配置:" + key); } return value;
    }
}
