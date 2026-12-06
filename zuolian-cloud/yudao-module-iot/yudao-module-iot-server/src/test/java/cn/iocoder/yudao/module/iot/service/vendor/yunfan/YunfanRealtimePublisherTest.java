package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.service.thirdparty.EmqxRealtimePublisher;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 云帆实时事件发布器单测（A 方案，05 §3.3）：外层同构 payload / Redis-EMQX 双发 / 失败不阻断上行链。
 *
 * <p>镜像 WeisensingRealtimePublisherTest（全假依赖）；云帆 MQTT 无 cmd，message 仅 type + 业务字段.
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class YunfanRealtimePublisherTest {

    private static final YunfanDeviceRegistry.DeviceIdentity IDENTITY =
            new YunfanDeviceRegistry.DeviceIdentity(5L, 1L, 88L, "860123456789012");

    private StringRedisTemplate redis;
    private EmqxRealtimePublisher emqx;
    private YunfanRealtimePublisher publisher;

    @BeforeEach
    void setUp() {
        redis = Mockito.mock(StringRedisTemplate.class);
        emqx = Mockito.mock(EmqxRealtimePublisher.class);
        publisher = new YunfanRealtimePublisher();
        ReflectionTestUtils.setField(publisher, "redis", redis);
        ReflectionTestUtils.setField(publisher, "emqx", emqx);
    }

    @Test
    void publishDualSendsEnvelopeIsomorphic() {
        publisher.publish(IDENTITY, "signs", Map.of("heartRate", 72, "fallStatus", 0));

        ArgumentCaptor<String> redisCaptor = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(YunfanRealtimePublisher.CHANNEL), redisCaptor.capture());
        String payload = redisCaptor.getValue();

        // 外层与中物云/维森链路同构（guard 零改动消费，A 方案）
        JsonNode event = JsonUtils.parseTree(payload);
        assertThat(event.path("tenantId").asLong()).isEqualTo(1L);
        assertThat(event.path("connectionId").asLong()).isZero(); // 云帆 deviceType=0 直连，无三方连接
        assertThat(event.path("deviceId").asText()).isEqualTo("5");
        assertThat(event.path("productId").asText()).isEqualTo("88");
        assertThat(event.path("supplierDeviceId").asText()).isEqualTo("860123456789012");
        assertThat(event.path("receivedAt").asLong()).isPositive();
        assertThat(event.path("messageId").asText()).isNotBlank();
        assertThat(event.path("message").path("type").asText()).isEqualTo("signs");
        assertThat(event.path("message").path("heartRate").asInt()).isEqualTo(72);
        assertThat(event.path("message").path("fallStatus").asInt()).isZero();

        // EMQX 共享 topic 收到同一 payload（A 方案按 deviceId）
        verify(emqx).publish(eq("5"), eq(payload));
    }

    @Test
    void redisFailureDoesNotBlockEmqxFanout() {
        Mockito.doThrow(new RuntimeException("redis down"))
                .when(redis).convertAndSend(anyString(), any());

        assertThatCode(() -> publisher.publish(IDENTITY, "signs", Map.of("online", 1)))
                .doesNotThrowAnyException();
        verify(emqx).publish(eq("5"), anyString());
    }

    @Test
    void redisFanoutDisabledStillPublishesEmqx() {
        ReflectionTestUtils.setField(publisher, "redisFanout", false);

        publisher.publish(IDENTITY, "alarm", Map.of("fallStatus", 1));

        verify(redis, never()).convertAndSend(anyString(), any());
        verify(emqx).publish(eq("5"), anyString());
    }

    @Test
    void emqxFailureIsSwallowed() {
        Mockito.doThrow(new RuntimeException("emqx down")).when(emqx).publish(anyString(), anyString());

        assertThatCode(() -> publisher.publish(IDENTITY, "signs", Map.of("online", 1)))
                .doesNotThrowAnyException();
    }

    @Test
    void nullMessageStillCarriesType() {
        publisher.publish(IDENTITY, "state", null);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(anyString(), captor.capture());
        JsonNode event = JsonUtils.parseTree(captor.getValue());
        assertThat(event.path("message").path("type").asText()).isEqualTo("state");
        assertThat(event.path("message").size()).isEqualTo(1); // 空业务字段：仅 type（云帆无 cmd）
    }
}