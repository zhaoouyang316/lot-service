package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import org.eclipse.paho.client.mqttv3.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class IotThirdPartyCollectorRecoveryTest {
    private IotThirdPartyCollector collector;
    private MqttClient client;
    private Object session;
    void prepare(int qos) throws Exception {
        collector=spy(new IotThirdPartyCollector()); client=mock(MqttClient.class);
        ReflectionTestUtils.setField(collector,"recoveryRegistry",mock(IotThirdPartyRecoveryRegistry.class));
        doReturn(client).when(collector).createClient(anyString(),anyString());
        var secrets=mock(IotThirdPartySecretCodec.class); when(secrets.decrypt(anyString())).thenReturn("test-password");
        ReflectionTestUtils.setField(collector,"secrets",secrets);
        Class<?> type=Class.forName(IotThirdPartyCollector.class.getName()+"$Session");
        var constructor=type.getDeclaredConstructor();constructor.setAccessible(true);session=constructor.newInstance();
        ReflectionTestUtils.setField(session,"config",new IotThirdPartyConnectionDO().setId(5L)
                .setBrokerUri("tcp://127.0.0.1:1883").setDeviceIds("TEST1").setPasswordEncrypted("encrypted"));
        ReflectionTestUtils.setField(session,"product",new IotProductDO().setId(29L));
        var adapter=mock(IotThirdPartyAdapter.class);when(adapter.topic("TEST1")).thenReturn("v1/monitor/devices/TEST1/stream");
        ReflectionTestUtils.setField(session,"adapter",adapter);
        var ack=mock(IMqttToken.class);when(ack.getGrantedQos()).thenReturn(new int[]{qos});
        when(client.subscribeWithResponse(anyString(),eq(1))).thenReturn(ack);
    }
    @Test void restoresExactSubscriptionAndReSubscribesAfterReconnect() throws Exception {
        prepare(1);assertThat(collector.isAutoStartup()).isTrue();
        ReflectionTestUtils.invokeMethod(collector,"connect",session);
        verify(client).setTimeToWait(10000);
        verify(client).connect(any(MqttConnectOptions.class));
        verify(client).subscribeWithResponse("v1/monitor/devices/TEST1/stream",1);
        ReflectionTestUtils.invokeMethod(collector,"connect",session);
        verify(client,times(2)).subscribeWithResponse("v1/monitor/devices/TEST1/stream",1);
    }
    @Test void rejectedSubscriptionIsNotReportedAsConnected() throws Exception {
        prepare(128);
        assertThatThrownBy(()->ReflectionTestUtils.invokeMethod(collector,"connect",session))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("未确认订阅成功");
    }
    @Test void collectorOnlyPublishesReadyAfterSubscriptionWithoutSendingRecoveryHttp() throws Exception {
        prepare(1);
        var registry=mock(IotThirdPartyRecoveryRegistry.class);
        var monitoring=mock(IotThirdPartyMonitoringService.class);
        ReflectionTestUtils.setField(collector,"recoveryRegistry",registry);
        ReflectionTestUtils.setField(collector,"monitoring",monitoring);
        when(client.isConnected()).thenReturn(true);
        ReflectionTestUtils.invokeMethod(collector,"publishRecoveryReady",session);
        verify(registry).invalidate(5L);
        ReflectionTestUtils.invokeMethod(collector,"connect",session);
        ReflectionTestUtils.invokeMethod(collector,"publishRecoveryReady",session);
        verify(registry).publish(argThat(r -> r.connectionId().equals(5L) && r.productId().equals(29L) && r.generation()!=null));
        verifyNoInteractions(monitoring);
    }
}
