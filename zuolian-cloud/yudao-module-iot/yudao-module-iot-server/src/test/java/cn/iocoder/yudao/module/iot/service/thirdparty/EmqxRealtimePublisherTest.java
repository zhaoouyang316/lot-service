package cn.iocoder.yudao.module.iot.service.thirdparty;

import org.eclipse.paho.client.mqttv3.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmqxRealtimePublisherTest {
    private EmqxRealtimePublisher publisher(MqttClient client) {
        var publisher = new EmqxRealtimePublisher();
        ReflectionTestUtils.setField(publisher, "enabled", true);
        ReflectionTestUtils.setField(publisher, "brokerUri", "tcp://192.168.11.243:1883");
        // @Value defaults only apply under Spring injection; set the raw field for plain unit tests.
        ReflectionTestUtils.setField(publisher, "topicPrefix", "guard/realtime/v1");
        ReflectionTestUtils.setField(publisher, "retrySeconds", 3600);
        if (client != null) ReflectionTestUtils.setField(publisher, "client", client);
        return publisher;
    }

    @Test
    void disabledOrMissingBrokerIsANoOp() {
        var disabled = new EmqxRealtimePublisher();
        ReflectionTestUtils.setField(disabled, "enabled", false);
        disabled.publish("91", "{}");
        var missing = new EmqxRealtimePublisher();
        ReflectionTestUtils.setField(missing, "enabled", true);
        missing.publish("91", "{}");
        assertThat(ReflectionTestUtils.getField(missing, "client")).isNull();
    }

    @Test
    void publishesEventJsonOnGuardTopicWithQosZeroAndNoRetain() throws Exception {
        var client = mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        publisher(client).publish("91", "{\"deviceId\":\"91\"}");
        var captor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(client).publish(eq("guard/realtime/v1/91"), captor.capture());
        assertThat(captor.getValue().getQos()).isZero();
        assertThat(captor.getValue().isRetained()).isFalse();
        assertThat(new String(captor.getValue().getPayload(), StandardCharsets.UTF_8))
                .isEqualTo("{\"deviceId\":\"91\"}");
    }

    @Test
    void publishFailureResetsClientAndNeverPropagates() throws Exception {
        var client = mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        doThrow(new MqttException(0)).when(client).publish(anyString(), any(MqttMessage.class));
        var publisher = publisher(client);
        publisher.publish("91", "{}");
        assertThat(ReflectionTestUtils.getField(publisher, "client")).isNull();
    }

    @Test
    void cooldownSkipsReconnectAttemptWhenClientIsDown() throws Exception {
        var client = mock(MqttClient.class);
        when(client.isConnected()).thenReturn(false);
        var publisher = publisher(client);
        ReflectionTestUtils.setField(publisher, "lastAttempt", new AtomicLong(System.currentTimeMillis()));
        publisher.publish("91", "{}");
        verify(client, never()).connect(any(MqttConnectOptions.class));
        verify(client, never()).publish(anyString(), any(MqttMessage.class));
    }
}
