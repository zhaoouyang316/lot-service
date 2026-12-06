package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import jakarta.annotation.Resource;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import cn.iocoder.yudao.framework.common.util.integration.JdbcIntegrationExchangeLog;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;

@Component
public class ZhongwuyunMonitoringClient implements IotThirdPartyMonitoringClient {
    @Resource private Environment environment;
    @Resource(name="iotIntegrationExchangeLog") private JdbcIntegrationExchangeLog exchangeLog;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public String adapterType() { return "zhongwuyun"; }

    @Override
    public void execute(String action, String serialNo, String reportId) throws Exception {
        if (!Set.of("start", "stop").contains(action)) throw new IllegalArgumentException("未知监测操作");
        validateConfiguration();
        String ak = required("guard.zhongwuyun.http.app-key"), secret = required("guard.zhongwuyun.http.app-secret");
        URI base = URI.create(required("guard.zhongwuyun.http.base-url"));
        String path = "/openapi/v2/monitoring/" + action;
        var values = new TreeMap<String, String>();
        values.put("serialNo", serialNo); values.put("reportId", reportId);
        String timestamp = Long.toString(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-AK", ak).header("X-Timestamp", timestamp).header("X-Nonce", nonce)
                .header("X-Signature", signature(ak, secret, timestamp, nonce, values))
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtils.toJsonString(values))).build();
        // 命令只发送一次，不自动重试；网络异常的执行结果由调用方标记为待确认。
        // [IOT-DEPLOY] Persist each actual vendor attempt (including recovery) in IoT's own
        // MySQL table before sending. Separate commit survives later business failure.
        var entry=exchangeLog.begin("OUTBOUND","MONITOR_"+action.toUpperCase(Locale.ROOT),"POST",path,
                TenantContextHolder.getTenantId(),serialNo,reportId,JsonUtils.toJsonString(values));
        HttpResponse<String> response=null;String error=null;
        try {
        response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("供应商 HTTP 状态 " + response.statusCode());
        var body = JsonUtils.parseTree(response.body());
        var data = body.path("data");
        int status = data.path("status").asInt(-1);
        boolean matches = "start".equals(action)
                ? reportId.equals(data.path("reportId").asText()) && (status == 1 || status == 2)
                : serialNo.equals(data.path("serialNo").asText()) && status == 1;
        if (!"200".equals(body.path("code").asText()) || !body.path("flag").asBoolean(false) || !matches)
            throw new IllegalStateException("供应商未确认" + ("start".equals(action) ? "启动" : "停止") + "成功，请核查本轮报告状态");
        } catch(Exception failure) {
            error=failure.getClass().getSimpleName();
            if(failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw failure;
        } finally {
            exchangeLog.complete(entry,response==null?null:response.statusCode(),response==null?null:response.body(),error);
        }
    }

    @Override
    public void validateConfiguration() {
        // 此规则已在测试环境跑通过，尚未取得供应商正式签名测试向量，须显式启用。
        if (!"HMAC_SHA256_FIXED_PREFIX".equals(environment.getProperty("guard.monitoring.signing-hypothesis")))
            throw new IllegalStateException("尚未启用已联调的中物云签名规则，请配置 guard.monitoring.signing-hypothesis");
        String ak = required("guard.zhongwuyun.http.app-key");
        String secret = required("guard.zhongwuyun.http.app-secret");
        URI base = URI.create(required("guard.zhongwuyun.http.base-url"));
        if (base.getHost() == null || base.getUserInfo() != null ||
                !("https".equals(base.getScheme()) || ("http".equals(base.getScheme()) &&
                environment.getProperty("guard.zhongwuyun.http.allow-insecure-http", Boolean.class, false))))
            throw new IllegalStateException("供应商 HTTP 地址配置无效");
    }

    static String signature(String ak, String secret, String timestamp, String nonce, SortedMap<String, String> values) throws Exception {
        var text = new StringBuilder("ak=").append(ak).append("&nonce=").append(nonce).append("&timestamp=").append(timestamp);
        values.forEach((k,v) -> text.append('&').append(k).append('=').append(v));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(text.toString().getBytes(StandardCharsets.UTF_8)));
    }
    private String required(String key) {
        String value = environment.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("缺少供应商配置：" + key);
        return value;
    }
}
