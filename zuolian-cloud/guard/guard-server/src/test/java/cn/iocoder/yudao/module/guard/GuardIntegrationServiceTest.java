package cn.iocoder.yudao.module.guard;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.ProbeResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunHttpConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.ZhongwuyunMqttConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.GuardMqttClientFactory;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

import cn.iocoder.yudao.module.guard.service.integration.GuardIntegrationService;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.*;
class GuardIntegrationServiceTest {
    final ZhongwuyunProperties properties = new ZhongwuyunProperties();
    final ZhongwuyunHttpConnectivityProbe http = mock(ZhongwuyunHttpConnectivityProbe.class);
    final ZhongwuyunMqttConnectivityProbe mqtt = mock(ZhongwuyunMqttConnectivityProbe.class);
    final GuardIntegrationService service = new GuardIntegrationService(properties, http, mqtt,
            Clock.fixed(Instant.parse("2026-10-27T00:00:00Z"), ZoneOffset.UTC));
    @Test void disabledIntegrationNeverCallsNetwork() {
        assertThat(service.checkConnectivity().http().state()).isEqualTo(State.DISABLED);
        verifyNoInteractions(http, mqtt);
    }
    @Test void mqttSuccessDoesNotClaimHttpAuthenticationAndDtoRoundTrips() throws Exception {
        properties.setConnectivityEnabled(true);
        properties.getHttp().setAppSecret("unit-secret"); properties.getMqtt().setPassword("unit-password");
        when(http.check()).thenReturn(new ProbeResult(State.REACHABLE, 200, "reachable"));
        when(mqtt.check()).thenReturn(new ProbeResult(State.AUTHENTICATED, null, "authenticated"));
        var result = service.checkConnectivity();
        assertThat(result.httpAuthentication()).isEqualTo("UNVERIFIED");
        var mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        String json = mapper.writeValueAsString(result);
        assertThat(json).doesNotContain("unit-secret", "unit-password", "appSecret", "password");
        assertThat(mapper.readValue(json, GuardConnectivityRespDTO.class)).isEqualTo(result);
    }
}
