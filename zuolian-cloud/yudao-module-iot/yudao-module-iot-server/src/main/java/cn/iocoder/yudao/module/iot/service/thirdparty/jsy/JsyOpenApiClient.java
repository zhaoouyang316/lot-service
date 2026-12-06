package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartySecretCodec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

/**
 * [IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 连接表凭据（appKey=username、appSecret=解密 passwordEncrypted、baseUrl=brokerUri）、SecretCodec；纯出站 HTTP，不依赖其他 server 实现
 * config: yudao.iot.jsy.*；超时沿用设计稿 §6.2（连接 5s / 读 10s），未做成配置项
 * state: 无本地状态；订阅状态外置连接表 + iot_jsy_scope（IOT-12）
 * idempotency: create/订阅类调用非幂等，由 JsySubscriptionSyncService 对账兜底；本客户端只负责可靠调用
 * failure: 429 指数退避重试≤3；401/403 不盲目重试（记日志告警，IOT-14）；超时抛异常由调用方决定补偿
 * verification: 签名构造有单测（JsyOpenApiClientTest）；真实联调待 P2（Q3 凭据已具备，Q14 入口 + IP 白名单未就绪）——不得写成「已联调」
 *
 * 及时优开放平台签名客户端（线上文档 v1.1 §3）：
 * 签名 = HMAC_SHA256(appSecret, appKey + timestamp + nonce + method + path + bodySha256)，小写 hex；
 * path 为完整请求路径（不含 query——文档未明确 query 是否参与签名，按 path-only 实现，联调时与对方确认）；
 * GET 无 body 时 bodySha256 = SHA256("")。
 */
@Component
@ConditionalOnProperty(prefix = "yudao.iot.jsy", name = "enabled", havingValue = "true")
public class JsyOpenApiClient {

    private static final Logger log = LoggerFactory.getLogger(JsyOpenApiClient.class);

    /** 供应商响应信封：{code, msg, data}，code=0 成功。 */
    public static final class JsyApiException extends RuntimeException {
        public final int code;
        public JsyApiException(int code, String message) { super(message); this.code = code; }
    }

    /** 订阅信息（subscription/list 响应条目；对账用）。时间字段为毫秒时间戳（2026-11-25 供应商约定）。 */
    public record ScopeInfo(long id, String scopeType, String scopeValue, String eventType) {}
    public record SubscriptionInfo(long id, String callbackUrl, int status, Long expireTime,
                                   Integer rateLimit, List<ScopeInfo> scopes) {}

    @Resource private IotThirdPartySecretCodec secrets;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    // ==================== 订阅管理 ====================

    /** 创建订阅（连接首次启用）；返回 subscriptionId。scopes ≤500 条/次；expireTime 为毫秒时间戳（不传=永久）。 */
    public long subscriptionCreate(IotThirdPartyConnectionDO config, String callbackUrl, String secretKey,
                                   Long expireTime, Integer rateLimit, List<String> deviceSns) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("callbackUrl", callbackUrl);
        body.put("secretKey", secretKey);
        if (expireTime != null) body.put("expireTime", expireTime);
        if (rateLimit != null) body.put("rateLimit", rateLimit);
        ArrayNode scopes = body.putArray("scopes");
        for (String sn : deviceSns) {
            ObjectNode scope = scopes.addObject();
            scope.put("scopeType", "DEVICE_SN");
            scope.put("scopeValue", sn);
            ArrayNode events = scope.putArray("eventTypes");
            events.add("TRAINING");
            events.add("BP_HR");
        }
        JsonNode data = exchange(config, "POST", "/subscription/create", null, body);
        long subscriptionId = data.path("subscriptionId").asLong(0);
        if (subscriptionId <= 0) throw new JsyApiException(1001, "创建订阅未返回 subscriptionId");
        return subscriptionId;
    }

    /** 追加订阅范围（设备登记后）。v1.1：单次最多 500 条，超限由调用方分批。 */
    public void subscriptionScopeAdd(IotThirdPartyConnectionDO config, long subscriptionId, List<String> deviceSns) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("subscriptionId", subscriptionId);
        ArrayNode scopes = body.putArray("scopes");
        for (String sn : deviceSns) {
            ObjectNode scope = scopes.addObject();
            scope.put("scopeType", "DEVICE_SN");
            scope.put("scopeValue", sn);
            ArrayNode events = scope.putArray("eventTypes");
            events.add("TRAINING");
            events.add("BP_HR");
        }
        exchange(config, "POST", "/subscription/scope/add", null, body);
    }

    /** 移除订阅范围（设备删除后；需要对方 scopeId）。 */
    public void subscriptionScopeRemove(IotThirdPartyConnectionDO config, long subscriptionId, List<Long> scopeIds) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("subscriptionId", subscriptionId);
        ArrayNode ids = body.putArray("scopeIds");
        scopeIds.forEach(ids::add);
        exchange(config, "POST", "/subscription/scope/remove", null, body);
    }

    /** 更新订阅配置（回调地址/启停/过期时间/限流）。null 字段不发送；expireTime 为毫秒时间戳。 */
    public void subscriptionUpdate(IotThirdPartyConnectionDO config, long subscriptionId, String callbackUrl,
                                   Integer status, Long expireTime, Integer rateLimit) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("subscriptionId", subscriptionId);
        if (callbackUrl != null && !callbackUrl.isBlank()) body.put("callbackUrl", callbackUrl);
        if (status != null) body.put("status", status);
        if (expireTime != null) body.put("expireTime", expireTime);
        if (rateLimit != null) body.put("rateLimit", rateLimit);
        exchange(config, "POST", "/subscription/update", null, body);
    }

    /** 取消订阅（逻辑删除，历史日志保留可查）。 */
    public void subscriptionCancel(IotThirdPartyConnectionDO config, long subscriptionId) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("subscriptionId", subscriptionId);
        exchange(config, "POST", "/subscription/cancel", null, body);
    }

    /** 批量取消本应用全部订阅（v1.1 新增；解约自助停止接收）。 */
    public void subscriptionCancelAll(IotThirdPartyConnectionDO config) {
        exchange(config, "POST", "/subscription/cancel-all", null, emptyBody());
    }

    /** 查询订阅列表（对账主通道，默认 1h）。 */
    public List<SubscriptionInfo> subscriptionList(IotThirdPartyConnectionDO config, int pageNo, int pageSize) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("pageNo", Integer.toString(pageNo));
        query.put("pageSize", Integer.toString(pageSize));
        JsonNode data = exchange(config, "GET", "/subscription/list", query, null);
        List<SubscriptionInfo> result = new ArrayList<>();
        for (JsonNode row : data.path("list")) {
            List<ScopeInfo> scopes = new ArrayList<>();
            for (JsonNode s : row.path("scopes")) {
                scopes.add(new ScopeInfo(s.path("id").asLong(), s.path("scopeType").asText(),
                        s.path("scopeValue").asText(), s.path("eventType").asText()));
            }
            result.add(new SubscriptionInfo(row.path("id").asLong(), row.path("callbackUrl").asText(),
                    row.path("status").asInt(1), row.path("expireTime").canConvertToLong() ? row.path("expireTime").asLong() : null,
                    row.path("rateLimit").canConvertToInt() ? row.path("rateLimit").asInt() : null, scopes));
        }
        return result;
    }

    // ==================== 数据查询（对账/补偿备用） ====================

    /** 训练记录分页（对账备用）。时间格式 yyyy-MM-dd HH:mm:ss，null 不传。 */
    public JsonNode trainingPage(IotThirdPartyConnectionDO config, String deviceSn,
                                 String startTime, String endTime, int pageNo, int pageSize) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("deviceSn", deviceSn);
        if (startTime != null) query.put("startTime", startTime);
        if (endTime != null) query.put("endTime", endTime);
        query.put("pageNo", Integer.toString(pageNo));
        query.put("pageSize", Integer.toString(pageSize));
        return exchange(config, "GET", "/training/page", query, null);
    }

    /** 血压心率分页（对账备用）。 */
    public JsonNode bpHrPage(IotThirdPartyConnectionDO config, String deviceSn, int pageNo, int pageSize) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("deviceSn", deviceSn);
        query.put("pageNo", Integer.toString(pageNo));
        query.put("pageSize", Integer.toString(pageSize));
        return exchange(config, "GET", "/bp-hr/page", query, null);
    }

    /** 批量查最新训练（可选）。 */
    public JsonNode trainingLatestBatch(IotThirdPartyConnectionDO config, List<String> deviceSns) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        ArrayNode sns = body.putArray("deviceSns");
        deviceSns.forEach(sns::add);
        return exchange(config, "POST", "/training/latest-batch", null, body);
    }

    /**
     * 增量拉取（补偿主通道，5min 定时）：按 deviceSn + eventType + since（含）拉新记录。
     * since/cursor 语义（按入库时间比对）为联调待确认项；游标由 JsyCompensationScheduler 外置 Redis。
     */
    public JsonNode recordsIncremental(IotThirdPartyConnectionDO config, String deviceSn,
                                       String eventType, String since, int limit) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("deviceSn", deviceSn);
        query.put("eventType", eventType);
        query.put("since", since);
        query.put("limit", Integer.toString(limit));
        return exchange(config, "GET", "/records/incremental", query, null);
    }

    // ==================== 推送日志 ====================

    /** 推送日志查询（dead=1 查死信；success=1/0 按结果）。null 参数不传。 */
    public JsonNode pushLogList(IotThirdPartyConnectionDO config, Long subscriptionId,
                                Integer success, Integer dead, int pageNo, int pageSize) {
        Map<String, String> query = new LinkedHashMap<>();
        if (subscriptionId != null) query.put("subscriptionId", Long.toString(subscriptionId));
        if (success != null) query.put("success", Integer.toString(success));
        if (dead != null) query.put("dead", Integer.toString(dead));
        query.put("pageNo", Integer.toString(pageNo));
        query.put("pageSize", Integer.toString(pageSize));
        return exchange(config, "GET", "/push-log/list", query, null);
    }

    /** 死信/失败日志人工重试。 */
    public void pushLogRetry(IotThirdPartyConnectionDO config, List<Long> logIds) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        ArrayNode ids = body.putArray("logIds");
        logIds.forEach(ids::add);
        exchange(config, "POST", "/push-log/retry", null, body);
    }

    // ==================== 数据导出（v1.1 新增） ====================

    /** 创建导出任务（限已订阅设备；eventType null=全部）。startTime/endTime 为毫秒时间戳（2026-11-25 供应商约定）。返回 exportId。 */
    public long exportCreate(IotThirdPartyConnectionDO config, List<String> deviceSns,
                             String eventType, Long startTime, Long endTime) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        ArrayNode sns = body.putArray("deviceSns");
        deviceSns.forEach(sns::add);
        if (eventType != null && !eventType.isBlank()) body.put("eventType", eventType);
        if (startTime != null) body.put("startTime", startTime);
        if (endTime != null) body.put("endTime", endTime);
        JsonNode data = exchange(config, "POST", "/export/create", null, body);
        long exportId = data.path("exportId").asLong(0);
        if (exportId <= 0) throw new JsyApiException(1001, "创建导出未返回 exportId");
        return exportId;
    }

    /** 查询导出任务状态（status：0 进行中/1 完成/2 失败；完成后 fileUrl 带签名 7 天有效）。 */
    public JsonNode exportGet(IotThirdPartyConnectionDO config, long exportId) {
        return exchange(config, "GET", "/export/" + exportId, null, null);
    }

    // ==================== 签名与传输（核心） ====================

    /**
     * 签名请求执行。path = baseUrl 的路径 + relPath（完整请求路径，不含 query）；
     * 429 指数退避重试（1s/2s/4s，≤3 次）；401/403 与非 2xx 不重试（IOT-14）。
     */
    private JsonNode exchange(IotThirdPartyConnectionDO config, String method, String relPath,
                              Map<String, String> query, ObjectNode body) {
        String appKey = config.getUsername();
        String appSecret = config.getPasswordEncrypted() == null ? null : secrets.decrypt(config.getPasswordEncrypted());
        if (appKey == null || appKey.isBlank() || appSecret == null || appSecret.isBlank())
            throw new JsyApiException(401, "连接缺少 appKey/appSecret，无法调用及时优开放接口");
        URI base = URI.create(config.getBrokerUri());
        String basePath = base.getRawPath() == null ? "" : base.getRawPath().replaceAll("/+$", "");
        String fullPath = basePath + relPath;
        String url = base.getScheme() + "://" + base.getRawAuthority() + fullPath + toQuery(query);

        byte[] bodyBytes = body == null ? new byte[0]
                : JsonUtils.toJsonString(body).getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = sign(appSecret, appKey, timestamp, nonce, method, fullPath, bodyBytes);

        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("X-App-Key", appKey)
                .header("X-Timestamp", timestamp)
                .header("X-Nonce", nonce)
                .header("X-Signature", signature);
        if ("POST".equals(method)) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(bodyBytes));
        } else {
            request.GET();
        }
        return sendWithRetry(config, request.build(), method, fullPath);
    }

    private JsonNode sendWithRetry(IotThirdPartyConnectionDO config, HttpRequest request,
                                   String method, String fullPath) {
        long backoffMillis = 1000;
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new JsyApiException(500, "调用及时优被中断：" + fullPath);
            } catch (Exception transport) {
                // 网络异常不自动重试副作用调用（IOT-14）：订阅类操作由对账兜底，补偿由下轮补拉。
                throw new JsyApiException(500, "及时优网络异常 " + transport.getClass().getSimpleName()
                        + "：" + fullPath);
            }
            int status = response.statusCode();
            if (status == 429 && attempt <= 3) {
                log.warn("[及时优限流 429] connection={} path={} 第{}次，退避{}ms后重试",
                        config.getId(), fullPath, attempt, backoffMillis);
                try { Thread.sleep(backoffMillis); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new JsyApiException(500, "退避等待被中断");
                }
                backoffMillis *= 2;
                continue;
            }
            if (status == 401 || status == 403) {
                log.warn("[及时优拒绝] connection={} path={} status={} body={}（签名/白名单/停用，不自动重试）",
                        config.getId(), fullPath, status, truncate(response.body()));
                throw new JsyApiException(status, "及时优拒绝（HTTP " + status + "）：" + fullPath);
            }
            if (status < 200 || status >= 300) {
                throw new JsyApiException(status, "及时优 HTTP " + status + "：" + fullPath);
            }
            JsonNode envelope = JsonUtils.parseTree(response.body());
            if (envelope == null) throw new JsyApiException(500, "及时优响应非 JSON：" + fullPath);
            int code = envelope.path("code").asInt(-1);
            if (code != 0) {
                throw new JsyApiException(code, "及时优业务错误 code=" + code + " msg="
                        + envelope.path("msg").asText("") + "：" + fullPath);
            }
            return envelope.path("data");
        }
    }

    /** 签名内容 = appKey + timestamp + nonce + method + path + bodySha256（小写 hex，线上文档 v1.1 §3.1）。 */
    static String sign(String appSecret, String appKey, String timestamp, String nonce,
                       String method, String path, byte[] body) {
        try {
            String bodySha256 = sha256Hex(body == null ? new byte[0] : body);
            String content = appKey + timestamp + nonce + method + path + bodySha256;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return hex(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception unavailable) {
            throw new IllegalStateException("JsyOpenApiClient 签名失败", unavailable);
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 不可用", unavailable);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static String toQuery(Map<String, String> params) {
        if (params == null || params.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("?");
        boolean first = true;
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (!first) sb.append('&');
            first = false;
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static ObjectNode emptyBody() {
        return JsonNodeFactory.instance.objectNode();
    }

    private static String truncate(String text) {
        if (text == null) return "";
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }
}
