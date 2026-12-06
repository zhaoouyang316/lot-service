package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.Reader;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 只查询明确的既有报告，不启动、不停止设备，不将查询结果冒充 HTTP 回调。 */
@EnabledIfSystemProperty(named = "guard.report-live-test", matches = "true")
class GuardReportLiveTest {
    @Test void queryExistingSimpleReports() throws Exception {
        Properties local = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of(System.getProperty("guard.local-config",
                "../../.guard-local.properties")), StandardCharsets.UTF_8)) { local.load(reader); }
        String[] devices = required(local, "guard.monitoring.device-ids").split(",");
        String[] serials = required(local, "guard.monitoring.serial-nos").split(",");
        assertThat(devices.length).isBetween(1, 2).isEqualTo(serials.length);
        assertThat(local.getProperty("guard.monitoring.signing-hypothesis")).isEqualTo("HMAC_SHA256_FIXED_PREFIX");
        URI base = URI.create(required(local, "guard.zhongwuyun.http.base-url"));
        assertThat(Set.of("https", "http")).contains(base.getScheme());
        if ("http".equals(base.getScheme())) {
            assertThat(local.getProperty("guard.zhongwuyun.http.allow-insecure-http")).isEqualTo("true");
        }
        var signer = new TrialZhongwuyunSigner(required(local, "guard.zhongwuyun.http.app-key"),
                required(local, "guard.zhongwuyun.http.app-secret"), Clock.systemUTC(),
                () -> UUID.randomUUID().toString().replace("-", ""));
        var mapper = new ObjectMapper();
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        String path = System.getProperty("guard.report.query-path", "/openapi/v3/monitor/simple-result");
        assertThat(Set.of("/openapi/v3/monitor/simple-result", "/openapi/v2/monitor/get-report-url",
                "/openapi/v3/monitor/ext-detail-result")).contains(path);
        var failures = new ArrayList<String>();
        int queried = 0;
        for (int i = 0; i < devices.length; i++) {
            String device = devices[i].trim();
            String report = System.getProperty("guard.monitoring.report-id." + device);
            if (report == null) { continue; }
            assertThat(report).matches("[A-Za-z0-9_-]{1,31}");
            queried++;
            byte[] body = mapper.writeValueAsBytes(Map.of("serialNo", serials[i].trim(), "reportId", report));
            var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json");
            signer.sign("POST", path, body).forEach(request::header);
            var response = http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode result;
            try { result = mapper.readTree(response.body()); }
            catch (Exception ex) { failures.add(device + ": non-JSON HTTP=" + response.statusCode()); continue; }
            JsonNode data = result == null ? mapper.nullNode() : result.path("data");
            String code = result == null ? "missing" : result.path("code").asText();
            boolean flag = result != null && result.path("flag").asBoolean(false);
            boolean present = (data.isObject() || data.isArray()) && !data.isEmpty();
            // 部分文档使用 report_id；如响应提供标识，则必须与请求一致。
            String returned = data.path("reportId").asText(data.path("report_id").asText(""));
            boolean matches = returned.isEmpty() || report.equals(returned);
            boolean urlQuery = "/openapi/v2/monitor/get-report-url".equals(path);
            boolean usableUrl = MonitoringProtocol.hasUsableReportUrl(data);
            boolean ready = response.statusCode() >= 200 && response.statusCode() < 300
                    && "200".equals(code) && flag && present && matches && (!urlQuery || usableUrl);
            System.out.println("Report query: device=" + device + ", reportId=" + report + ", HTTP="
                    + response.statusCode() + ", code=" + code + ", flag=" + flag
                    + ", nonemptyData=" + present + ", returnedIdPresent=" + !returned.isEmpty()
                    + ", identityMatches=" + matches + ", ready=" + ready + ", path=" + path
                    + ", usableReportUrl=" + usableUrl);
            if (urlQuery) {
                System.out.println("Report URL shape: textual=" + data.path("reportUrl").isTextual()
                        + ", blank=" + data.path("reportUrl").asText().isBlank()
                        + ", length=" + data.path("reportUrl").asText().length());
            }
            // 只列结构，不输出完整健康报告、链接、签名或供应商原始错误文本。
            if (data.isObject()) {
                var fields = new ArrayList<String>();
                data.fieldNames().forEachRemaining(fields::add);
                System.out.println("Report data fields: " + fields);
            }
            String output = System.getProperty("guard.report.url-output");
            if (ready && "/openapi/v2/monitor/get-report-url".equals(path) && output != null) {
                URI reportUrl = MonitoringProtocol.normalizeReportUrl(data.path("reportUrl").asText());
                assertThat(Set.of("https", "http")).contains(reportUrl.getScheme());
                assertThat(reportUrl.getHost()).isNotBlank();
                assertThat(reportUrl.getUserInfo()).isNull();
                // 仅显式本地导出报告链接，不打印链接访问参数或另行返回的 key。
                Files.writeString(Path.of(output), reportUrl.toString(), StandardCharsets.UTF_8);
                System.out.println("Report URL exported to explicit local destination; separate key not exported");
            }
            if (!ready) { failures.add(device + ": HTTP=" + response.statusCode() + ", code=" + code); }
        }
        assertThat(queried).as("通过 VM 参数指定至少一份已知 reportId").isPositive();
        assertThat(failures).as("报告查询未就绪；这不是回调接收验证").isEmpty();
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) { throw new IllegalStateException("缺少测试配置：" + key); }
        return value;
    }
}
