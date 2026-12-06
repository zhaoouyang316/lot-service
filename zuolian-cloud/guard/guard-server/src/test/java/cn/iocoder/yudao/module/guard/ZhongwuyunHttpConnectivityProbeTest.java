package cn.iocoder.yudao.module.guard;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.ProbeResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunHttpConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.ZhongwuyunMqttConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.GuardMqttClientFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.stream.Stream;
import javax.net.ssl.SSLHandshakeException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

import java.net.http.*;
import java.io.IOException;
import org.mockito.ArgumentCaptor;
class ZhongwuyunHttpConnectivityProbeTest {
    final ZhongwuyunProperties properties = new ZhongwuyunProperties();
    final HttpClient client = mock(HttpClient.class);
    final ZhongwuyunHttpConnectivityProbe probe = new ZhongwuyunHttpConnectivityProbe(properties, client);
    @Test @SuppressWarnings("unchecked")
    void http401ProvesOnlyReachabilityAndSendsNoCredentials() throws Exception {
        properties.getHttp().setAppSecret("unit-secret");
        HttpResponse<Void> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(401);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var result = probe.check();
        assertThat(result.state()).isEqualTo(State.REACHABLE);
        assertThat(result.remoteCode()).isEqualTo(401);
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().method()).isEqualTo("HEAD");
        assertThat(request.getValue().headers().map()).isEmpty();
        assertThat(request.getValue().timeout()).isPresent();
    }
    @Test void rejectsCleartextBeforeConnecting() {
        properties.getHttp().setBaseUrl("http://example.invalid");
        assertThat(probe.check().state()).isEqualTo(State.FAILED);
        verifyNoInteractions(client);
    }
    @Test void rawExceptionsAreNotExposed() throws Exception {
        when(client.send(any(), any())).thenThrow(new IOException("unit-secret"));
        var result = probe.check();
        assertThat(result.state()).isEqualTo(State.FAILED);
        assertThat(result.detail()).doesNotContain("unit-secret");
    }

    @ParameterizedTest
    @MethodSource("transportFailures")
    void identifiesFailureStageWithoutExposingExceptionText(IOException failure, String expectedDetail) throws Exception {
        when(client.send(any(), any())).thenThrow(failure);
        var result = probe.check();
        assertThat(result.state()).isEqualTo(State.FAILED);
        assertThat(result.detail()).contains(expectedDetail).doesNotContain("unit-secret");
    }

    static Stream<Arguments> transportFailures() {
        var unresolved = new ConnectException("unit-secret");
        unresolved.initCause(new UnknownHostException("unit-secret"));
        return Stream.of(
                Arguments.of(unresolved, "域名解析失败"),
                Arguments.of(new SSLHandshakeException("unit-secret"), "TLS 握手"),
                Arguments.of(new HttpConnectTimeoutException("unit-secret"), "建立连接超时"),
                Arguments.of(new HttpTimeoutException("unit-secret"), "请求等待超时"));
    }

    @Test @SuppressWarnings("unchecked")
    void explicitlyConfirmedHttpTestEnvironmentCanBeProbedWithoutCredentials() throws Exception {
        properties.getHttp().setBaseUrl("http://healthtest.woosleep.cn/");
        properties.getHttp().setAllowInsecureHttp(true);
        HttpResponse<Void> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        assertThat(probe.check().state()).isEqualTo(State.REACHABLE);
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().uri().toString()).isEqualTo("http://healthtest.woosleep.cn/");
        assertThat(request.getValue().method()).isEqualTo("HEAD");
        assertThat(request.getValue().headers().map()).isEmpty();
    }
}
