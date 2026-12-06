package cn.iocoder.yudao.module.guard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 对已经启动的单体/网关执行真实 HTTP 回调验收，不启动设备、不使用用户登录。
 * 显式开启时会在目标收件箱留下 CBTEST-* 测试记录，不触碰真实报告。
 */
@EnabledIfSystemProperty(named = "guard.callback-live-test", matches = "true")
class GuardCallbackHttpLiveTest {
    private static final String PREFIX = "/v2-pass/guard/report/";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    private static URI base;

    @BeforeAll static void configuration() throws Exception {
        String address = System.getProperty("guard.callback.base-url");
        assertThat(address).as("必须显式指定待验收单体或网关地址").isNotBlank();
        base = URI.create(address);
        assertThat(base.getScheme()).isIn("http", "https");
        assertThat(base.getHost()).isNotBlank();
        assertThat(base.getUserInfo()).isNull();
        assertThat(base.getRawQuery()).isNull();
    }

    @Test void noticeWorksWithoutUserLoginAndAcceptsDuplicateDelivery() throws Exception {
        String report = reportId();
        var body = Map.of("serialNo", "CALLBACK-HTTP-TEST", "reportId", report, "type", 1);
        accepted(post("notice", body));
        accepted(post("notice", body));
    }

    @Test void resultWorksWithoutTokenOrUserIdentity() throws Exception {
        String report = reportId();
        var body = Map.of("serialNo", "CALLBACK-HTTP-TEST", "reportId", report, "reportType", "SLEEP",
                "reportUrl", "http://healthtest.woosleep.cn/web/quickCheckReport?reportId=" + report,
                "timestamp", System.currentTimeMillis(), "status", "COMPLETED");
        accepted(post("result", body));
    }

    @Test void adminEndpointsStillRequireUserLogin() throws Exception {
        var request = HttpRequest.newBuilder(base.resolve("/admin-api/system/user/profile/get"))
                .timeout(Duration.ofSeconds(15)).header("tenant-id", "1").GET().build();
        var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(JSON.readTree(response.body()).path("code").asInt()).isEqualTo(401);
    }

    @Test void invalidNoticeReturnsSupplierFailureInsteadOfLoginPrompt() throws Exception {
        var response = post("notice", Map.of("serialNo", "CALLBACK-HTTP-TEST", "type", 1));
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(response.body()).path("flag").asBoolean()).isFalse();
    }

    private static String reportId() { return "CBTEST-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20); }

    private static HttpResponse<String> post(String action, Map<String, ?> body) throws Exception {
        String path = PREFIX + action;
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        return HTTP.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void accepted(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode ack = JSON.readTree(response.body());
        assertThat(ack.path("code").asText()).isEqualTo("200");
        assertThat(ack.path("flag").asBoolean()).isTrue();
        assertThat(ack.path("message").asText()).isEqualTo("回调接收成功");
        assertThat(ack.has("data")).isFalse();
    }
}
