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

import org.eclipse.paho.client.mqttv3.*;
import org.mockito.ArgumentCaptor;
class ZhongwuyunMqttConnectivityProbeTest {
    final ZhongwuyunProperties properties = new ZhongwuyunProperties();
    final GuardMqttClientFactory factory = mock(GuardMqttClientFactory.class);
    final IMqttClient client = mock(IMqttClient.class);
    final ZhongwuyunMqttConnectivityProbe probe = new ZhongwuyunMqttConnectivityProbe(properties, factory);
    void configure() throws Exception {
        properties.getMqtt().setEnabled(true);
        properties.getMqtt().setUsername("test-user");
        properties.getMqtt().setPassword("unit-password");
        when(factory.create(anyString(), anyString())).thenReturn(client);
    }
    @Test void disabledDoesNotCreateClient() {
        assertThat(probe.check().state()).isEqualTo(State.DISABLED);
        verifyNoInteractions(factory, client);
    }
    @Test void loginUsesCleanSessionAndClosesWithoutSubscribeOrPublish() throws Exception {
        configure(); when(client.isConnected()).thenReturn(true);
        assertThat(probe.check().state()).isEqualTo(State.AUTHENTICATED);
        var id = ArgumentCaptor.forClass(String.class);
        verify(factory).create(eq("tcp://120.26.22.159:1883"), id.capture());
        assertThat(id.getValue()).startsWith("guard-").hasSizeLessThanOrEqualTo(23);
        var options = ArgumentCaptor.forClass(MqttConnectOptions.class);
        verify(client).connect(options.capture());
        assertThat(options.getValue().isCleanSession()).isTrue();
        assertThat(options.getValue().isAutomaticReconnect()).isFalse();
        assertThat(options.getValue().getConnectionTimeout()).isEqualTo(5);
        verify(client).isConnected();
        verify(client).disconnectForcibly(0, 1000);
        verify(client).close(); verifyNoMoreInteractions(client);
    }
    @Test void failedAuthenticationClosesClientAndRedactsMessage() throws Exception {
        configure();
        doThrow(new MqttException(MqttException.REASON_CODE_FAILED_AUTHENTICATION)).when(client).connect(any());
        var result = probe.check();
        assertThat(result.state()).isEqualTo(State.FAILED);
        assertThat(result.remoteCode()).isEqualTo(MqttException.REASON_CODE_FAILED_AUTHENTICATION);
        assertThat(result.detail()).doesNotContain("unit-password");
        verify(client).close();
    }
}
