package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 显式手动补传真实用户参数一次；默认跳过，不调用后台网页接口、不重试、不重新启动检测。 */
@EnabledIfSystemProperty(named = "guard.supplement-live-test", matches = "true")
class GuardSupplementLiveTest {
    @Test void supplementConfirmedUserInfoOnce() throws Exception {
        Properties local = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of(System.getProperty("guard.local-config",
                "../../.guard-local.properties")), StandardCharsets.UTF_8)) { local.load(reader); }
        String device = System.getProperty("guard.monitoring.only-device", "");
        MonitoringProtocol.topic(device);
        String report = System.getProperty("guard.monitoring.report-id." + device, "");
        assertThat(report).matches("[A-Za-z0-9_-]{1,31}");
        String[] devices = required(local, "guard.monitoring.device-ids").split(",");
        String[] serials = required(local, "guard.monitoring.serial-nos").split(",");
        assertThat(devices.length).isBetween(1, 2).isEqualTo(serials.length);
        String serial = null;
        for (int i = 0; i < devices.length; i++) {
            if (device.equals(devices[i].trim())) { serial = serials[i].trim(); }
        }
        assertThat(serial).as("只能操作已配置设备").isNotBlank();
        assertThat(local.getProperty("guard.monitoring.user-info-confirmed")).as("先确认真实性别和公斤体重").isEqualTo("true");
        int age = Integer.parseInt(required(local, "guard.monitoring.user.age"));
        int gender = Integer.parseInt(required(local, "guard.monitoring.user.gender"));
        BigDecimal height = new BigDecimal(required(local, "guard.monitoring.user.height-cm"));
        BigDecimal weight = new BigDecimal(required(local, "guard.monitoring.user.weight-kg"));
        assertThat(age).isBetween(1, 120);
        assertThat(gender).isIn(1, 2); // 供应商 OpenAPI：1女，2男，不能照搬后台 sex 编码。
        assertThat(height.signum()).isPositive();
        assertThat(weight.signum()).isPositive();
        BigDecimal metres = height.movePointLeft(2);
        String bmi = weight.divide(metres.multiply(metres), 2, RoundingMode.HALF_UP).toPlainString();
        var body = new LinkedHashMap<String, Object>();
        body.put("serialNo", serial); body.put("reportId", report);
        body.put("age", age); body.put("height", height.toPlainString());
        body.put("weight", weight.toPlainString()); body.put("gender", Integer.toString(gender)); body.put("bmi", bmi);
        // 白名单字段，不发送姓名、手机号、memberId、生日、生产后台 Token 或 Cookie。
        var mapper = new ObjectMapper();
        byte[] bytes = mapper.writeValueAsBytes(body);
        assertThat(local.getProperty("guard.monitoring.signing-hypothesis")).isEqualTo("HMAC_SHA256_FIXED_PREFIX");
        URI base = URI.create(required(local, "guard.zhongwuyun.http.base-url"));
        assertThat(base.getHost()).as("此手动测试仅用于已确认的测试环境").isEqualTo("healthtest.woosleep.cn");
        assertThat(base.getUserInfo()).isNull();
        assertThat(base.getScheme()).isEqualTo("http");
        assertThat(local.getProperty("guard.zhongwuyun.http.allow-insecure-http")).isEqualTo("true");
        String path = "/openapi/v3/monitor/supplement-user-info";
        var signer = new TrialZhongwuyunSigner(required(local, "guard.zhongwuyun.http.app-key"),
                required(local, "guard.zhongwuyun.http.app-secret"), Clock.systemUTC(),
                () -> UUID.randomUUID().toString().replace("-", ""));
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        signer.sign("POST", path, bytes).forEach(request::header);
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var response = http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        var result = mapper.readTree(response.body());
        assertThat(result).isNotNull();
        int status = result.path("data").path("status").asInt(-1);
        System.out.println("Supplement result: device=" + device + ", reportId=" + report
                + ", HTTP=" + response.statusCode() + ", code=" + result.path("code").asText()
                + ", flag=" + result.path("flag").asBoolean(false) + ", status=" + status
                + "; no retry; report generation/callback not yet verified");
        assertThat(response.statusCode()).isBetween(200, 299);
        assertThat(result.path("code").asText()).isEqualTo("200");
        assertThat(result.path("flag").asBoolean(false)).isTrue();
        assertThat(result.path("data").path("reportId").asText()).isEqualTo(report);
        assertThat(status).isIn(1, 2);
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) { throw new IllegalStateException("缺少测试配置：" + key); }
        return value;
    }
}
