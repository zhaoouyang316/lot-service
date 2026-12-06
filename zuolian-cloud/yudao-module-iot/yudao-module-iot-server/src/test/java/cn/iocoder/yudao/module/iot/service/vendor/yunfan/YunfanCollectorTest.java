package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云帆 MQTT 采集器单测（05 §3.1/§3.4）：识别门禁/投影/去重/presence/双发/告警冷却/离线检查/租约。
 *
 * <p>镜像 IotThirdPartyCollectorRecoveryTest（反射构造私有 Packet/调私有方法）+ WeisensingUpstreamDispatcherTest
 * （receive 全假依赖 + 真实 adapter）；纯 JUnit5 + Mockito，无 Spring/MQTT broker.
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖 + 真实 adapter）
 */
class YunfanCollectorTest {

    private static final String IMEI = "860123456789012";
    private static final String TOPIC = "/Radar60FL/" + IMEI + "/sys/property/post";
    private static final YunfanDeviceRegistry.DeviceIdentity IDENTITY =
            new YunfanDeviceRegistry.DeviceIdentity(5L, 1L, 88L, IMEI);

    private YunfanCollector collector;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private YunfanDeviceRegistry registry;
    private YunfanOnlineService online;
    private YunfanRealtimePublisher realtime;
    private IotDeviceMessageProducer producer;
    private IotProductMapper products;
    private IotDeviceMapper devices;
    private YunfanCommandService commandService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        collector = new YunfanCollector();
        redis = Mockito.mock(StringRedisTemplate.class);
        valueOps = Mockito.mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.hasKey(anyString())).thenReturn(false);
        registry = Mockito.mock(YunfanDeviceRegistry.class);
        online = Mockito.mock(YunfanOnlineService.class);
        realtime = Mockito.mock(YunfanRealtimePublisher.class);
        producer = Mockito.mock(IotDeviceMessageProducer.class);
        products = Mockito.mock(IotProductMapper.class);
        devices = Mockito.mock(IotDeviceMapper.class);
        commandService = Mockito.mock(YunfanCommandService.class);
        YunfanProperties properties = new YunfanProperties();
        properties.setEnabled(true);
        ReflectionTestUtils.setField(collector, "properties", properties);
        ReflectionTestUtils.setField(collector, "redis", redis);
        ReflectionTestUtils.setField(collector, "registry", registry);
        ReflectionTestUtils.setField(collector, "online", online);
        ReflectionTestUtils.setField(collector, "realtime", realtime);
        ReflectionTestUtils.setField(collector, "producer", producer);
        ReflectionTestUtils.setField(collector, "products", products);
        ReflectionTestUtils.setField(collector, "devices", devices);
        ReflectionTestUtils.setField(collector, "commandService", commandService);
        ReflectionTestUtils.setField(collector, "dedupSeconds", 5);
        ReflectionTestUtils.setField(collector, "alarmCooldownSeconds", 60);
    }

    private static IotDeviceDO device() {
        IotDeviceDO device = IotDeviceDO.builder().id(5L).productId(88L).deviceType(0).state(0).build();
        device.setTenantId(1L);
        return device;
    }

    private void invokeReceive(String topic, String body) throws Exception {
        Class<?> packetType = Class.forName(YunfanCollector.class.getName() + "$Packet");
        var ctor = packetType.getDeclaredConstructor(String.class, byte[].class);
        ctor.setAccessible(true);
        Object packet = ctor.newInstance(topic, body.getBytes(StandardCharsets.UTF_8));
        Method receive = YunfanCollector.class.getDeclaredMethod("receive", packetType);
        receive.setAccessible(true);
        receive.invoke(collector, packet);
    }

    private void mockKnown() {
        when(registry.resolve(IMEI)).thenReturn(Optional.of(IDENTITY));
        when(devices.selectById(5L)).thenReturn(device());
    }

    @Test
    void receiveValidPacketRecordsProjectsPublishes() throws Exception {
        mockKnown();
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"online\":\"1\",\"heartBeat\":\"1\"}}");

        verify(online).record(any(IotDeviceDO.class));
        ArgumentCaptor<Map<String, Object>> signs = ArgumentCaptor.forClass(Map.class);
        verify(realtime).publish(eq(IDENTITY), eq("signs"), signs.capture());
        assertThat(signs.getValue()).containsEntry("online", 1).containsEntry("heartBeat", 1)
                .containsKey("receivedTime");
        ArgumentCaptor<IotDeviceMessage> msg = ArgumentCaptor.forClass(IotDeviceMessage.class);
        verify(producer).sendDeviceMessage(msg.capture());
        assertThat(msg.getValue().getMethod()).isEqualTo(IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod());
        assertThat(msg.getValue().getDeviceId()).isEqualTo(5L);
        assertThat(collector.getTotalPackets()).isEqualTo(1);
        assertThat(collector.getDedupSkipped()).isZero();
    }

    @Test
    void unknownImeiDroppedWithoutProcessing() throws Exception {
        when(registry.resolve(IMEI)).thenReturn(Optional.empty());
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"online\":\"1\"}}");

        verify(online, never()).record(any());
        verify(realtime, never()).publish(any(), anyString(), any());
        verify(producer, never()).sendDeviceMessage(any());
        assertThat(collector.getDroppedUnknown()).isEqualTo(1);
    }

    @Test
    void dedupSkipsProcessing() throws Exception {
        mockKnown();
        when(redis.hasKey(anyString())).thenReturn(true);
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"online\":\"1\"}}");

        verify(online, never()).record(any());
        verify(realtime, never()).publish(any(), anyString(), any());
        verify(producer, never()).sendDeviceMessage(any());
        assertThat(collector.getDedupSkipped()).isEqualTo(1);
    }

    @Test
    void fallAlarmEmittedOnJumpAndSuppressedWithinCooldown() throws Exception {
        mockKnown();
        // 首帧 prev=null 触发；冷却 SETNX 首次 true、二次 false（60s 内不重复）
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true, false);
        String body = "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"fallStatus\":\"1\"}}";
        invokeReceive(TOPIC, body);
        invokeReceive(TOPIC, body);

        verify(realtime, times(2)).publish(eq(IDENTITY), eq("signs"), any());
        ArgumentCaptor<Map<String, Object>> alarmCaptor = ArgumentCaptor.forClass(Map.class);
        verify(realtime, times(1)).publish(eq(IDENTITY), eq("alarm"), alarmCaptor.capture());
        assertThat(alarmCaptor.getValue().get("alertType")).isEqualTo("FALL");
    }

    @Test
    void sustainedAlarmStateNotRepublished() throws Exception {
        mockKnown();
        // 前值=1（已触发过）：持续 fallStatus=1 不重复告警（协议「状态变化上报」语义）
        when(valueOps.get(eq(YunfanCollector.ALARM_STATE_PREFIX + "5:FALL"))).thenReturn("1");
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"fallStatus\":\"1\"}}");

        verify(realtime, times(1)).publish(eq(IDENTITY), eq("signs"), any());
        verify(realtime, never()).publish(eq(IDENTITY), eq("alarm"), any());
    }

    @Test
    void helpAlarmOnAskForHelpJump() throws Exception {
        mockKnown();
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"askForHelp\":\"1\"}}");

        ArgumentCaptor<Map<String, Object>> alarmCaptor = ArgumentCaptor.forClass(Map.class);
        verify(realtime, times(1)).publish(eq(IDENTITY), eq("alarm"), alarmCaptor.capture());
        assertThat(alarmCaptor.getValue().get("alertType")).isEqualTo("HELP");
    }

    @Test
    void heartbeatAlarmOnOneToZeroJump() throws Exception {
        mockKnown();
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        // 心跳 1→0（正常→异常）触发 HEARTBEAT 告警
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"heartBeat\":\"0\"}}");

        ArgumentCaptor<Map<String, Object>> alarmCaptor = ArgumentCaptor.forClass(Map.class);
        verify(realtime, times(1)).publish(eq(IDENTITY), eq("alarm"), alarmCaptor.capture());
        assertThat(alarmCaptor.getValue().get("alertType")).isEqualTo("HEARTBEAT");
    }

    @Test
    void heartbeatNormalValueNeverAlarms() throws Exception {
        mockKnown();
        // heartBeat=1（正常）非触发值：不告警，仅刷状态
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"heartBeat\":\"1\"}}");

        verify(realtime, times(1)).publish(eq(IDENTITY), eq("signs"), any());
        verify(realtime, never()).publish(eq(IDENTITY), eq("alarm"), any());
    }

    @Test
    void nonPostResponseIgnored() throws Exception {
        mockKnown();
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"opt\":\"get\",\"res\":\"success\",\"params\":{}}");

        verify(online, never()).record(any());
        verify(realtime, never()).publish(any(), anyString(), any());
        verify(producer, never()).sendDeviceMessage(any());
    }

    @Test
    void badTopicDropped() throws Exception {
        invokeReceive("invalid/topic", "{\"version\":\"1.0\",\"method\":\"post\",\"params\":{\"online\":\"1\"}}");

        verify(registry, never()).resolve(anyString());
        assertThat(collector.getDroppedUnknown()).isEqualTo(1);
    }

    @Test
    void offlineCheckInvokesOnlinePerYunfanProduct() {
        IotProductDO product = IotProductDO.builder().id(88L).protocolType("yunfan").build();
        product.setTenantId(1L);
        when(products.selectListByProtocolType("yunfan")).thenReturn(List.of(product));
        when(valueOps.get(YunfanCollector.LEASE_KEY)).thenReturn("owner");

        ReflectionTestUtils.invokeMethod(collector, "checkOffline");

        verify(online).checkProduct(eq(88L), any(BooleanSupplier.class));
    }

    @Test
    void leaseAcquiredViaSetIfAbsent() {
        when(valueOps.setIfAbsent(eq(YunfanCollector.LEASE_KEY), anyString(), any(Duration.class)))
                .thenReturn(true);

        Boolean held = ReflectionTestUtils.invokeMethod(collector, "acquireOrRenewLease");

        assertThat(held).isTrue();
    }

    @Test
    void leaseRenewedWhenAlreadyOwner() {
        when(valueOps.setIfAbsent(eq(YunfanCollector.LEASE_KEY), anyString(), any(Duration.class)))
                .thenReturn(false);
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(), any())).thenReturn(1L);

        Boolean held = ReflectionTestUtils.invokeMethod(collector, "acquireOrRenewLease");

        assertThat(held).isTrue();
    }

    // ---------- 阶段4：opt 响应路由 / 下行发布 / reconcile 命令集成 ----------

    @Test
    void optResponseRoutedToCommandService() throws Exception {
        mockKnown();
        invokeReceive(TOPIC, "{\"version\":\"1.0\",\"opt\":\"set\",\"res\":\"success\",\"params\":{\"fallSwitch\":\"1\"}}");

        verify(commandService).markResponse(eq(IMEI), eq("set"), eq("success"), anyString());
        verify(online, never()).record(any());
        verify(producer, never()).sendDeviceMessage(any());
    }

    @Test
    void publishDownlinkPublishesToSetTopic() throws Exception {
        MqttClient client = Mockito.mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        ReflectionTestUtils.setField(collector, "client", client);

        boolean ok = collector.publishDownlink(IMEI, "set", "{\"version\":\"1.0\",\"method\":\"set\",\"params\":{}}");

        assertThat(ok).isTrue();
        ArgumentCaptor<MqttMessage> msg = ArgumentCaptor.forClass(MqttMessage.class);
        verify(client).publish(eq("/Radar60FL/" + IMEI + "/sys/property/set"), msg.capture());
        assertThat(new String(msg.getValue().getPayload(), StandardCharsets.UTF_8)).contains("\"method\":\"set\"");
    }

    @Test
    void publishDownlinkReturnsFalseWhenDisconnected() {
        // client 未连接（null）→ false，命令服务据此置 FAIL
        assertThat(collector.publishDownlink(IMEI, "set", "{}")).isFalse();
    }

    @Test
    void reconcileDrainsCommandsAndScansTimeouts() {
        when(valueOps.setIfAbsent(eq(YunfanCollector.LEASE_KEY), anyString(), any(Duration.class))).thenReturn(true);
        YunfanProperties props = (YunfanProperties) ReflectionTestUtils.getField(collector, "properties");
        props.getMqtt().setBrokerUri("tcp://localhost:1883");
        MqttClient client = Mockito.mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        ReflectionTestUtils.setField(collector, "client", client);
        when(products.selectListByProtocolType("yunfan")).thenReturn(List.of());

        ReflectionTestUtils.invokeMethod(collector, "reconcile");

        verify(commandService).drainQueue(any());
        verify(commandService).scanTimeouts();
    }
}