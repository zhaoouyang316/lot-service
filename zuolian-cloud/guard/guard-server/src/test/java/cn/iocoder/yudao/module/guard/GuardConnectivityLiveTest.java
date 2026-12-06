package cn.iocoder.yudao.module.guard;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunHttpConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.ZhongwuyunMqttConnectivityProbe;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.Reader;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.Properties;
import static org.assertj.core.api.Assertions.assertThat;
/** Explicit opt-in: no subscription, publishing, or monitoring commands. */
@EnabledIfSystemProperty(named = "guard.live-test", matches = "true")
class GuardConnectivityLiveTest {
    @Test void checkHttpReachability() throws Exception {
        var p = loadConfiguration();
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var http = new ZhongwuyunHttpConnectivityProbe(p, client).check();
        System.out.println("Guard HTTP: " + http);
        System.out.println("Guard HTTP business authentication: UNVERIFIED");
        assertThat(http.state()).withFailMessage("HTTP 未通过：%s；MQTT 请查看独立测试结果。", http.detail())
                .isEqualTo(State.REACHABLE);
    }

    @Test void checkMqttAuthentication() throws Exception {
        var p = loadConfiguration();
        p.getMqtt().setEnabled(true);
        var mqtt = new ZhongwuyunMqttConnectivityProbe(p,
                (uri, id) -> new MqttClient(uri, id, new MemoryPersistence())).check();
        System.out.println("Guard MQTT: " + mqtt);
        assertThat(mqtt.state()).withFailMessage("MQTT 未通过：%s；reasonCode=%s", mqtt.detail(), mqtt.remoteCode())
                .isEqualTo(State.AUTHENTICATED);
    }

    private ZhongwuyunProperties loadConfiguration() throws Exception {
        Path path = Path.of(System.getProperty("guard.local-config", "../../.guard-local.properties"));
        Properties local = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { local.load(reader); }
        var p = new ZhongwuyunProperties();
        p.getHttp().setBaseUrl(local.getProperty("guard.zhongwuyun.http.base-url"));
        p.getHttp().setAllowInsecureHttp(Boolean.parseBoolean(
                local.getProperty("guard.zhongwuyun.http.allow-insecure-http", "false")));
        p.getMqtt().setBrokerUri(local.getProperty("guard.zhongwuyun.mqtt.broker-uri"));
        p.getMqtt().setUsername(local.getProperty("guard.zhongwuyun.mqtt.username"));
        p.getMqtt().setPassword(local.getProperty("guard.zhongwuyun.mqtt.password"));
        return p;
    }
}
