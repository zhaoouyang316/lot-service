package cn.iocoder.yudao.module.guard.monitoring;

import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunRequestSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/** 仅测试用的协议假设，不是供应商已确认的生产签名；不进入业务 JAR。 */
public final class TrialZhongwuyunSigner implements ZhongwuyunRequestSigner {
    private final String appKey;
    private final String appSecret;
    private final Clock clock;
    private final Supplier<String> nonce;
    public TrialZhongwuyunSigner(String appKey, String appSecret, Clock clock, Supplier<String> nonce) {
        if (appKey == null || appKey.isBlank() || appSecret == null || appSecret.isBlank()) {
            throw new IllegalArgumentException("测试 AK/SK 未配置");
        }
        this.appKey = appKey; this.appSecret = appSecret; this.clock = clock; this.nonce = nonce;
    }
    @Override
    public Map<String, String> sign(String method, String path, byte[] jsonBody) {
        try {
            String timestamp = Long.toString(clock.millis());
            String random = nonce.get();
            var node = new ObjectMapper().readTree(jsonBody);
            var fields = new TreeMap<String, String>();
            node.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isValueNode()) { throw new IllegalArgumentException("试验签名仅支持平面参数"); }
                if (!entry.getValue().isNull() && !entry.getValue().asText().isEmpty()) {
                    fields.put(entry.getKey(), entry.getValue().asText());
                }
            });
            // 文档假设：固定公共前缀，然后业务参数按 ASCII 排序。不枚举其他组合。
            StringBuilder canonical = new StringBuilder("ak=").append(appKey).append("&nonce=").append(random)
                    .append("&timestamp=").append(timestamp);
            fields.forEach((key, value) -> canonical.append('&').append(key).append('=').append(value));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signature = Base64.getEncoder().encodeToString(mac.doFinal(canonical.toString().getBytes(StandardCharsets.UTF_8)));
            return Map.of("X-AK", appKey, "X-Timestamp", timestamp, "X-Nonce", random, "X-Signature", signature);
        } catch (Exception ex) {
            throw new IllegalStateException("试验签名生成失败，请供应商确认规则");
        }
    }
}
