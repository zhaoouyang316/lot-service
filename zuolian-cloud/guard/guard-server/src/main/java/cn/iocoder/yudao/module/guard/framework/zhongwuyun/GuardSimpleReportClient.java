package cn.iocoder.yudao.module.guard.framework.zhongwuyun;

import cn.iocoder.yudao.framework.common.util.integration.JdbcIntegrationExchangeLog;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** [IOT-DEPLOY] Guard-owned simple-report HTTP client, not an App controller or callback
 * worker. Does not control IoT internals. Call only after an appropriate report callback.
 * Caller supplies trusted tenant/report association; no automatic query/command retries.
 */
@Component
@ConditionalOnProperty(prefix="guard.zhongwuyun.callback",name="enabled",havingValue="true")
public class GuardSimpleReportClient {
    @Resource private Environment environment;
    @Resource(name="guardIntegrationExchangeLog") private JdbcIntegrationExchangeLog exchangeLog;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public JsonNode query(Long trustedTenant,String serialNo,String reportId)throws Exception {
        if(serialNo==null || !serialNo.matches("[A-Za-z0-9_.:-]{1,128}") || reportId==null || !reportId.matches("[A-Za-z0-9_.:-]{1,31}"))
            throw new IllegalArgumentException("设备号或报告号格式错误");
        if(!"HMAC_SHA256_FIXED_PREFIX".equals(environment.getProperty("guard.monitoring.signing-hypothesis")))
            throw new IllegalStateException("尚未启用已联调的签名规则");
        URI base=URI.create(required("guard.zhongwuyun.http.base-url"));
        if(base.getHost()==null || base.getUserInfo()!=null || !("https".equals(base.getScheme()) ||
                ("http".equals(base.getScheme()) && environment.getProperty("guard.zhongwuyun.http.allow-insecure-http",Boolean.class,false))))
            throw new IllegalStateException("供应商地址无效");
        String ak=required("guard.zhongwuyun.http.app-key"),secret=required("guard.zhongwuyun.http.app-secret");
        String timestamp=Long.toString(System.currentTimeMillis()),nonce=UUID.randomUUID().toString().replace("-","");
        var values=new TreeMap<String,String>();values.put("reportId",reportId);values.put("serialNo",serialNo);
        StringBuilder canonical=new StringBuilder("ak=").append(ak).append("&nonce=").append(nonce).append("&timestamp=").append(timestamp);
        values.forEach((k,v)->canonical.append('&').append(k).append('=').append(v));
        var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String signature=Base64.getEncoder().encodeToString(mac.doFinal(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        String endpoint="/openapi/v3/monitor/simple-result",body=JsonUtils.toJsonString(values);
        var request=HttpRequest.newBuilder(base.resolve(endpoint)).timeout(Duration.ofSeconds(15))
                .header("Content-Type","application/json").header("X-AK",ak).header("X-Timestamp",timestamp)
                .header("X-Nonce",nonce).header("X-Signature",signature).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var entry=exchangeLog.begin("OUTBOUND","SIMPLE_REPORT_QUERY","POST",endpoint,trustedTenant,serialNo,reportId,body);
        HttpResponse<String> response=null;String error=null;
        try {
            response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if(response.statusCode()!=200)throw new IllegalStateException("供应商HTTP状态 "+response.statusCode());
            // Business 205/403 stays visible in response and the journal, never rewritten to success.
            return JsonUtils.parseTree(response.body());
        } catch(Exception failure) {
            error=failure.getClass().getSimpleName();
            if(failure instanceof InterruptedException)Thread.currentThread().interrupt();
            throw failure;
        } finally {exchangeLog.complete(entry,response==null?null:response.statusCode(),response==null?null:response.body(),error);}
    }
    private String required(String name) {
        String value=environment.getProperty(name);
        if(value==null || value.isBlank())throw new IllegalStateException("缺少供应商配置："+name);
        return value;
    }
}
