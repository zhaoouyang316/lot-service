package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.service.thirdparty.EmqxRealtimePublisher;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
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
 * 维森实时事件发布器单测（§5.4）：外层同构 payload / Redis-EMQX 双发 / 失败不阻断上行链。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class WeisensingRealtimePublisherTest {

    private static final WeisensingDeviceRegistry.DeviceIdentity IDENTITY =
            new WeisensingDeviceRegistry.DeviceIdentity(5L, 1L, 88L, "1234567890");

    private StringRedisTemplate redis;
    private EmqxRealtimePublisher emqx;
    private WeisensingRealtimePublisher publisher;

    @BeforeEach
    void setUp() {
        redis = Mockito.mock(StringRedisTemplate.class);
        emqx = Mockito.mock(EmqxRealtimePublisher.class);
        publisher = new WeisensingRealtimePublisher();
        ReflectionTestUtils.setField(publisher, "redis", redis);
        ReflectionTestUtils.setField(publisher, "emqx", emqx);
    }

    @Test
    void publishDualSendsEnvelopeIsomorphic() {
        publisher.publish(IDENTITY, "signs", "0x04", Map.of("heartRate", 72, "isBed", 1));

        ArgumentCaptor<String> redisCaptor = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(WeisensingRealtimePublisher.CHANNEL), redisCaptor.capture());
        String payload = redisCaptor.getValue();

        // 外层与中物云链路同构（guard 零改动消费，§5.4）
        JsonNode event = JsonUtils.parseTree(payload);
        assertThat(event.path("tenantId").asLong()).isEqualTo(1L);
        assertThat(event.path("connectionId").asLong()).isZero(); // 维森无三方连接（§7.6）
        assertThat(event.path("deviceId").asText()).isEqualTo("5");
        assertThat(event.path("productId").asText()).isEqualTo("88");
        assertThat(event.path("supplierDeviceId").asText()).isEqualTo("1234567890");
        assertThat(event.path("receivedAt").asLong()).isPositive();
        assertThat(event.path("messageId").asText()).isNotBlank();
        assertThat(event.path("message").path("type").asText()).isEqualTo("signs");
        assertThat(event.path("message").path("cmd").asText()).isEqualTo("0x04");
        assertThat(event.path("message").path("heartRate").asInt()).isEqualTo(72);
        assertThat(event.path("message").path("isBed").asInt()).isEqualTo(1);

        // EMQX 演示通道收到同一 payload（topic 按 deviceId）
        verify(emqx).publish(eq("5"), eq(payload));
    }

    @Test
    void redisFailureDoesNotBlockEmqxFanout() {
        Mockito.doThrow(new RuntimeException("redis down"))
                .when(redis).convertAndSend(anyString(), any());

        assertThatCode(() -> publisher.publish(IDENTITY, "heartbeat", "0x02", Map.of("deviceTime", 1L)))
                .doesNotThrowAnyException();
        verify(emqx).publish(eq("5"), anyString());
    }

    @Test
    void redisFanoutDisabledStillPublishesEmqx() {
        ReflectionTestUtils.setField(publisher, "redisFanout", false);

        publisher.publish(IDENTITY, "alarm", "0x0C", Map.of("raw", 1));

        verify(redis, never()).convertAndSend(anyString(), any());
        verify(emqx).publish(eq("5"), anyString());
    }

    @Test
    void emqxFailureIsSwallowed() {
        Mockito.doThrow(new RuntimeException("emqx down")).when(emqx).publish(anyString(), anyString());

        assertThatCode(() -> publisher.publish(IDENTITY, "onbed", "0x07", Map.of("isBed", 1)))
                .doesNotThrowAnyException();
    }

    @Test
    void nullMessageStillCarriesTypeAndCmd() {
        publisher.publish(IDENTITY, "heartbeat", "0x02", null);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(anyString(), captor.capture());
        JsonNode event = JsonUtils.parseTree(captor.getValue());
        assertThat(event.path("message").path("type").asText()).isEqualTo("heartbeat");
        assertThat(event.path("message").path("cmd").asText()).isEqualTo("0x02");
        assertThat(event.path("message").size()).isEqualTo(2); // 空业务字段：仅 type/cmd
    }
}
