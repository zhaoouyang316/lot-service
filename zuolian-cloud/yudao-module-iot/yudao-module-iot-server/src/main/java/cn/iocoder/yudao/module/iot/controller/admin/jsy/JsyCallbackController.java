package cn.iocoder.yudao.module.iot.controller.admin.jsy;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.thirdparty.JsyIotAdapter;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.framework.jsy.config.JsyProperties;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyConnectionService;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartySecretCodec;
import cn.iocoder.yudao.module.iot.service.thirdparty.jsy.JsyCallbackProcessor;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 及时优（JSY）回调端点（设计稿 §6.1）：每连接独立 URL，直接定位租户/连接/secretKey。
 * 依赖：SecurityConfiguration 精确放行 buildAdminApi("/iot/jsy/callback/**")（免登录但强制验签，IOT-10）；
 *      APISIX 生产入口同一前缀分流（Q14）。集成/独立同一实现。
 * 状态：同步段必须 <5s（验签→时间戳→eventId 幂等→入队→立即 200）；耗时处理在 worker 异步执行。
 * 幂等：eventId SETNX TTL 48h；队列满先 DEL 幂等键再回 503（否则对方同 eventId 重试被吞→丢消息）。
 * 验证：设计稿 §11.1 模拟回调用例矩阵（正常/重复/签名错误/时间戳过期/未登记/队列满）。
 */
@Slf4j
@RestController
@RequestMapping("/iot/jsy/callback")
@ConditionalOnProperty(prefix = "yudao.iot.jsy", name = "enabled", havingValue = "true")
public class JsyCallbackController {

    @Resource private IotThirdPartyConnectionService connections;
    @Resource private IotThirdPartySecretCodec secrets;
    @Resource private StringRedisTemplate redis;
    @Resource private JsyProperties properties;
    @Resource private JsyCallbackProcessor processor;

    @PostMapping("/{connectionId}")
    public ResponseEntity<String> callback(
            @PathVariable Long connectionId,
            @RequestHeader(value = "X-JSY-Event-Id", required = false) String eventId,
            @RequestHeader(value = "X-JSY-Event-Type", required = false) String eventType,
            @RequestHeader(value = "X-JSY-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-JSY-Signature", required = false) String signature,
            @RequestBody byte[] body) {
        // 1. 定位连接（回调免登录无租户上下文，忽略租户拦截器按全局 ID 查）。
        IotThirdPartyConnectionDO config;
        try {
            config = TenantUtils.executeIgnore(() -> connections.get(connectionId));
        } catch (RuntimeException missing) {
            return ResponseEntity.status(404).body("connection not found");
        }
        if (!"jsy".equals(config.getAdapterType()) || config.getCallbackSecretEncrypted() == null) {
            return ResponseEntity.status(404).body("connection not found");
        }
        // 2. 参数完整性与事件类型白名单。
        if (eventId == null || eventId.isBlank() || eventType == null || timestamp == null
                || signature == null || body == null || body.length == 0) {
            return ResponseEntity.badRequest().body("missing headers or body");
        }
        if (body.length > 65536) {
            return ResponseEntity.status(413).body("payload too large");
        }
        if (!JsyIotAdapter.EVENT_TYPES.contains(eventType)) {
            return ResponseEntity.badRequest().body("unsupported eventType");
        }
        // 3. 时间戳偏差校验（±5 分钟，与对方调用侧对齐）。
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException invalid) {
            return ResponseEntity.status(401).body("invalid timestamp");
        }
        if (Math.abs(System.currentTimeMillis() - ts)
                > properties.getCallback().getTimestampSkewMinutes() * 60_000L) {
            return ResponseEntity.status(401).body("timestamp expired");
        }
        // 4. 验签 HMAC_SHA256(secretKey, eventId + timestamp + body)，小写 hex，常量时间比较。
        String secret = secrets.decrypt(config.getCallbackSecretEncrypted());
        String content = eventId + timestamp + new String(body, StandardCharsets.UTF_8);
        String expected = hmacSha256Hex(secret, content);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8))) {
            log.warn("[及时优回调验签失败] connection={} eventId={}", connectionId, eventId);
            return ResponseEntity.status(401).body("invalid signature");
        }
        // 5. eventId 幂等（重试最长跨度≈8.6h，48h 覆盖）；已存在直接 200。
        String eventKey = "iot:jsy:event:" + eventId;
        Boolean first = redis.opsForValue().setIfAbsent(eventKey, "1",
                Duration.ofHours(properties.getCallback().getEventTtlHours()));
        if (!Boolean.TRUE.equals(first)) {
            return ResponseEntity.ok("duplicate");
        }
        // 6. 投递有界队列；队列满先回滚幂等键再回 503（让对方按重试策略重推，不丢消息）。
        boolean queued = processor.enqueue(new JsyCallbackProcessor.JsyEvent(
                config.getTenantId(), connectionId, eventId, eventType, body));
        if (!queued) {
            redis.delete(eventKey);
            log.warn("[及时优回调队列满] connection={} eventId={}，回 503 让对方重推", connectionId, eventId);
            return ResponseEntity.status(503).body("queue full");
        }
        // 7. 立即 200（耗时处理在 worker 异步执行）。
        return ResponseEntity.ok("ok");
    }

    private static String hmacSha256Hex(String secret, String content) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("HmacSHA256 不可用", unavailable);
        }
    }
}