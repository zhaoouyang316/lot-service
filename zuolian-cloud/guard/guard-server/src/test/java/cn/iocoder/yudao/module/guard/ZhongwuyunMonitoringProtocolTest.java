package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.monitoring.MonitoringProtocol;
import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

class ZhongwuyunMonitoringProtocolTest {
    private final ObjectMapper mapper = new ObjectMapper();
    @Test void rejectsWildcardDeviceSubscriptions() {
        assertThatThrownBy(() -> MonitoringProtocol.topic("+" )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonitoringProtocol.topic("a/#")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void onlyMatchesThisDeviceAndCurrentReport() throws Exception {
        var event = mapper.readTree("{\"msgType\":\"VITAL_DATA\",\"deviceId\":\"SN1\",\"reportId\":\"R1\",\"payload\":{\"heartRate\":70}}");
        assertThat(MonitoringProtocol.isCurrentVital(MonitoringProtocol.topic("SN1"), "SN1", "R1", event)).isTrue();
        assertThat(MonitoringProtocol.isCurrentVital(MonitoringProtocol.topic("SN2"), "SN1", "R1", event)).isFalse();
        assertThat(MonitoringProtocol.isCurrentVital(MonitoringProtocol.topic("SN1"), "SN1", "OLD", event)).isFalse();
    }
    @Test void deviceStateDoesNotCountAsVitalData() throws Exception {
        var event = mapper.readTree("{\"msgType\":\"DEVICE_STATE\",\"deviceId\":\"SN1\",\"payload\":{\"state\":4}}");
        assertThat(MonitoringProtocol.isCurrentVital(MonitoringProtocol.topic("SN1"), "SN1", "R1", event)).isFalse();
    }
    @Test void businessFailureCannotBeMistakenForSuccessfulStart() throws Exception {
        assertThat(MonitoringProtocol.startAccepted(mapper.readTree("{\"code\":200,\"flag\":true,\"data\":{\"status\":1,\"reportId\":\"R1\"}}"),"R1")).isTrue();
        assertThat(MonitoringProtocol.startAccepted(mapper.readTree("{\"code\":200,\"flag\":true,\"data\":{\"status\":3,\"reportId\":\"R1\"}}"),"R1")).isFalse();
        assertThat(MonitoringProtocol.startAccepted(mapper.readTree("{\"code\":401,\"flag\":false}"),"R1")).isFalse();
    }
    @Test void experimentalSignerMatchesAnIndependentHmacFixture() {
        var signer = new TrialZhongwuyunSigner("unit-ak", "unit-secret", Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), () -> "unit-nonce");
        var headers = signer.sign("POST", "/openapi/v2/monitoring/start",
                "{\"serialNo\":\"SN1\",\"reportId\":\"R1\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(headers.get("X-Signature")).isEqualTo("qBub9BGEK04G44/BgIequb6ppGcdwdpj15cvExN3taM=");
        assertThat(headers.values()).doesNotContain("unit-secret");
    }
    @Test void completionAndReportEventsMustBelongToTheExactTask() throws Exception {
        var complete = mapper.readTree("{\"msgType\":\"COMPLETE_NOTICE\",\"deviceId\":\"SN1\",\"reportId\":\"R1\"}");
        String topic = MonitoringProtocol.topic("SN1");
        assertThat(MonitoringProtocol.isCurrentEvent(topic, "SN1", "R1", "COMPLETE_NOTICE", complete)).isTrue();
        assertThat(MonitoringProtocol.isCurrentEvent(topic, "SN1", "OLD", "COMPLETE_NOTICE", complete)).isFalse();
        assertThat(MonitoringProtocol.isCurrentEvent(topic, "SN1", "R1", "REPORT_DATA", complete)).isFalse();
        assertThat(MonitoringProtocol.isCurrentEvent(MonitoringProtocol.topic("SN2"), "SN1", "R1", "COMPLETE_NOTICE", complete)).isFalse();
        var ready = mapper.readTree("{\"msgType\":\"REPORT_DATA\",\"deviceId\":\"SN1\",\"reportId\":\"R1\"}");
        assertThat(MonitoringProtocol.isCurrentEvent(topic, "SN1", "R1", "REPORT_DATA", ready)).isTrue();
    }
    @Test void successfulEnvelopeMustNotMakeAnEmptyOrInvalidReportUrlUsable() throws Exception {
        for (String json : new String[]{"{}", "{\"reportUrl\":null}", "{\"reportUrl\":\"\"}",
                "{\"reportUrl\":\"/web/report\"}", "{\"reportUrl\":\"javascript:alert(1)\"}"}) {
            assertThat(MonitoringProtocol.hasUsableReportUrl(mapper.readTree(json))).isFalse();
        }
        var data = mapper.readTree("{\"reportUrl\":\"https://healthtest.woosleep.cn/web/report?reportId=R1&x=a%2Bb\"}");
        assertThat(MonitoringProtocol.hasUsableReportUrl(data)).isTrue();
        assertThat(MonitoringProtocol.normalizeReportUrl(data.path("reportUrl").asText()).toString())
                .isEqualTo("http://healthtest.woosleep.cn/web/report?reportId=R1&x=a%2Bb");
        assertThat(MonitoringProtocol.normalizeReportUrl("https://health.ciotcp.com/web/report").getScheme()).isEqualTo("https");
    }
}
