package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingDeviceInfoDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingAlarmRecordMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingDeviceInfoMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota.WeisensingOtaSessionService;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 上行分发器单测：三态门禁/命令分发/属性上报/告警判定与冷却/被动应答/上下线（§5.2/§5.3）。
 *
 * <p>同步执行器 + 全假依赖（无数据库/消息总线）；出站帧经 EmbeddedChannel 断言。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingUpstreamDispatcherTest {

    private static final long SC = 1234567890L;
    private static final Long PRODUCT_ID = 88L;
    private static final WeisensingDeviceRegistry.DeviceIdentity IDENTITY =
            new WeisensingDeviceRegistry.DeviceIdentity(5L, 1L, PRODUCT_ID, String.valueOf(SC));

    private WeisensingDeviceRegistry deviceRegistry;
    private WeisensingSessionRegistry sessionRegistry;
    private IotDeviceMessageProducer producer;
    private WeisensingDeviceInfoMapper deviceInfoMapper;
    private WeisensingAlarmRecordMapper alarmMapper;
    private WeisensingCommandService commandService;
    private WeisensingOtaSessionService otaSessionService;
    private WeisensingRealtimePublisher realtimePublisher;
    private WeisensingUpstreamDispatcher dispatcher;
    private MutableClock clock;
    private EmbeddedChannel channel;

    @BeforeEach
    void setUp() {
        deviceRegistry = Mockito.mock(WeisensingDeviceRegistry.class);
        sessionRegistry = Mockito.mock(WeisensingSessionRegistry.class);
        producer = Mockito.mock(IotDeviceMessageProducer.class);
        deviceInfoMapper = Mockito.mock(WeisensingDeviceInfoMapper.class);
        alarmMapper = Mockito.mock(WeisensingAlarmRecordMapper.class);
        commandService = Mockito.mock(WeisensingCommandService.class);
        otaSessionService = Mockito.mock(WeisensingOtaSessionService.class);
        realtimePublisher = Mockito.mock(WeisensingRealtimePublisher.class);
        clock = new MutableClock();
        dispatcher = new WeisensingUpstreamDispatcher();
        ReflectionTestUtils.setField(dispatcher, "deviceRegistry", deviceRegistry);
        ReflectionTestUtils.setField(dispatcher, "sessionRegistry", sessionRegistry);
        ReflectionTestUtils.setField(dispatcher, "deviceMessageProducer", producer);
        ReflectionTestUtils.setField(dispatcher, "deviceInfoMapper", deviceInfoMapper);
        ReflectionTestUtils.setField(dispatcher, "alarmRecordMapper", alarmMapper);
        ReflectionTestUtils.setField(dispatcher, "commandService", commandService);
        ReflectionTestUtils.setField(dispatcher, "otaSessionService", otaSessionService);
        ReflectionTestUtils.setField(dispatcher, "realtimePublisher", realtimePublisher);
        dispatcher.setExecutor(Runnable::run);
        dispatcher.setClock(clock);
        when(deviceRegistry.resolve(anyLong())).thenReturn(null);
        when(deviceRegistry.resolve(SC)).thenReturn(new WeisensingDeviceRegistry.Result.Known(IDENTITY));
        when(sessionRegistry.channel(anyLong())).thenReturn(null); // 默认无活跃会话（真断开路径）
        channel = new EmbeddedChannel();
    }

    // ---------- 辅助 ----------

    private static WeisensingFrame frame(int cmd, byte[] data) {
        return new WeisensingFrame(SC, System.currentTimeMillis() / 1000, cmd, data);
    }

    private WeisensingFrame readOutbound() {
        return channel.<WeisensingFrame>readOutbound();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sentProperties() {
        ArgumentCaptor<IotDeviceMessage> captor = ArgumentCaptor.forClass(IotDeviceMessage.class);
        verify(producer, atLeast(0)).sendDeviceMessage(captor.capture());
        return captor.getAllValues().stream()
                .filter(m -> IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod().equals(m.getMethod()))
                .map(m -> (Map<String, Object>) m.getParams())
                .toList();
    }

    private long sentStateCount(String method) {
        ArgumentCaptor<IotDeviceMessage> captor = ArgumentCaptor.forClass(IotDeviceMessage.class);
        verify(producer, atLeast(0)).sendDeviceMessage(captor.capture());
        return captor.getAllValues().stream()
                .filter(m -> method.equals(m.getMethod()))
                .count();
    }

    private static byte[] vitalData(int bedStatus, int hr, int br, int motion, int liquid) {
        byte[] data = new byte[11];
        data[0] = 0x00; data[1] = 0x2A; // Number=42
        data[2] = (byte) bedStatus;
        data[3] = (byte) hr;
        data[4] = (byte) br;
        data[5] = (byte) motion;
        data[6] = (byte) liquid;
        data[7] = 0x0E; data[8] = 0x49; // 36.57℃
        data[9] = (byte) 0xFF; data[10] = (byte) 0xFF;
        return data;
    }

    private static byte[] heartbeatData() {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(0x63); out.write(0x26); // AppVer LE
        out.write(';');
        out.write(0x01); out.write(0x20); // BootVer LE
        out.write(';');
        out.writeBytes("HOME".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("pass1234".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        byte[] wifiMac = new byte[18];
        System.arraycopy("AA:BB:CC:DD:EE:FF".getBytes(StandardCharsets.US_ASCII), 0, wifiMac, 0, 17);
        out.writeBytes(wifiMac);
        out.write(';');
        out.writeBytes("example.invalid".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.write(0xBB); out.write(0xDC); // PORT 48092 大端
        out.write(';');
        byte[] btMac = new byte[18];
        System.arraycopy("11:22:33:44:55:66".getBytes(StandardCharsets.US_ASCII), 0, btMac, 0, 17);
        out.writeBytes(btMac);
        out.writeBytes("89860123456789012345".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(0x01); out.write(0x01); out.write(0x00); out.write(0x00);
        return out.toByteArray();
    }

    // ---------- 0x04 体征 ----------

    @Test
    void vitalSignPostsPropertyAndAcks() {
        dispatcher.accept(channel, frame(0x04, vitalData(1, 72, 16, 3, 0)));

        WeisensingFrame ack = readOutbound();
        assertThat(ack).isNotNull();
        assertThat(ack.cmd()).isEqualTo(0x67);
        assertThat(ack.scCode()).isEqualTo(SC);

        assertThat(sentProperties()).hasSize(1);
        Map<String, Object> params = sentProperties().get(0);
        assertThat(params)
                .containsEntry("number", 42)
                .containsEntry("isBed", 1)
                .containsEntry("heartRate", 72)
                .containsEntry("breathRate", 16)
                .containsEntry("bodyMontion", 3) // 沿用现有物模型拼写
                .containsEntry("liquid", 0)
                .containsEntry("temperature", 36.57);
        verifyNoInteractions(deviceInfoMapper);
        verifyNoInteractions(alarmMapper);
    }

    @Test
    void vitalSignAckThrottledPerDevice() {
        // 首帧立即回 0x67（2026-11-17 用户拍板：2 分钟一次即可，在床 5s/包不逐帧回执）
        dispatcher.accept(channel, frame(0x04, vitalData(1, 72, 16, 3, 0)));
        assertThat(readOutbound().cmd()).isEqualTo(0x67);

        // 节流期内（30s 后）第二帧：属性照发但不回 0x67
        clock.advanceMillis(30_000);
        dispatcher.accept(channel, frame(0x04, vitalData(1, 74, 18, 3, 0)));
        assertThat(readOutbound()).isNull();
        assertThat(sentProperties()).hasSize(2);

        // 超过 2 分钟第三帧：恢复回 0x67
        clock.advanceMillis(120_000);
        dispatcher.accept(channel, frame(0x04, vitalData(1, 76, 20, 3, 0)));
        WeisensingFrame ack = readOutbound();
        assertThat(ack).isNotNull();
        assertThat(ack.cmd()).isEqualTo(0x67);
    }

    @Test
    void vitalSignInvalidFieldsSkippedInProperty() {
        dispatcher.accept(channel, frame(0x04, vitalData(1, 0xFF, 0xFF, 0, 0)));

        Map<String, Object> params = sentProperties().get(0);
        assertThat(params).doesNotContainKeys("heartRate", "breathRate");
        assertThat(params).containsKey("temperature"); // 36.57 有效
    }

    @Test
    void vitalSignBedAbnormalAndLiquidAlarms() {
        dispatcher.accept(channel, frame(0x04, vitalData(2, 72, 16, 3, 1)));

        ArgumentCaptor<WeisensingAlarmRecordDO> captor = ArgumentCaptor.forClass(WeisensingAlarmRecordDO.class);
        verify(alarmMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(WeisensingAlarmRecordDO::getAlarmType)
                .containsExactlyInAnyOrder(WeisensingAlarmRecordDO.ALARM_TYPE_BED_ABNORMAL,
                        WeisensingAlarmRecordDO.ALARM_TYPE_LIQUID);
        assertThat(captor.getAllValues().get(0).getDeviceId()).isEqualTo(5L);
        assertThat(captor.getAllValues().get(0).getHandleStatus())
                .isEqualTo(WeisensingAlarmRecordDO.HANDLE_STATUS_NONE);
        // 告警冷却：同一类型短时间内不重复入库
        clock.advanceMillis(30_000);
        dispatcher.accept(channel, frame(0x04, vitalData(2, 72, 16, 3, 1)));
        verify(alarmMapper, times(2)).insert(any(WeisensingAlarmRecordDO.class));
        // 冷却期过后恢复入库
        clock.advanceMillis(31_000);
        dispatcher.accept(channel, frame(0x04, vitalData(2, 72, 16, 3, 1)));
        verify(alarmMapper, times(4)).insert(any(WeisensingAlarmRecordDO.class));
    }

    // ---------- 0x03 时间请求 ----------

    @Test
    void timeRequestRepliesTimeSync() {
        dispatcher.accept(channel, frame(0x03, new byte[0]));

        WeisensingFrame reply = readOutbound();
        assertThat(reply).isNotNull();
        assertThat(reply.cmd()).isEqualTo(0x64);
        assertThat(reply.data()).hasSize(14);
        String time = new String(reply.data(), StandardCharsets.US_ASCII);
        assertThat(time).matches("\\d{14}"); // yyyyMMddHHmmss
        assertThat(readOutbound()).isNull(); // 仅一帧应答
    }

    // ---------- 0x02 心跳 ----------

    @Test
    void heartbeatUpsertsInfoAndAcks() {
        when(deviceInfoMapper.selectByDeviceId(5L)).thenReturn(null);
        dispatcher.accept(channel, frame(0x02, heartbeatData()));

        WeisensingFrame ack = readOutbound();
        assertThat(ack).isNotNull();
        assertThat(ack.cmd()).isEqualTo(0x71);

        // 0x02 同时是 0x62 查询命令的应答 → markAcked（§5.5-5）
        verify(commandService).markAcked(5L, 0x02, heartbeatData());

        ArgumentCaptor<WeisensingDeviceInfoDO> insertCaptor = ArgumentCaptor.forClass(WeisensingDeviceInfoDO.class);
        verify(deviceInfoMapper).insert(insertCaptor.capture());
        WeisensingDeviceInfoDO inserted = insertCaptor.getValue();
        assertThat(inserted.getDeviceId()).isEqualTo(5L);
        assertThat(inserted.getScCode()).isEqualTo(String.valueOf(SC));
        assertThat(inserted.getWifiSsid()).isEqualTo("HOME");
        assertThat(inserted.getServerAddress()).isEqualTo("example.invalid");
        assertThat(inserted.getServerPort()).isEqualTo(48092);
        assertThat(inserted.getLastHeartbeatTime()).isNotNull();

        // 已存在行 → 字段级合并 update
        when(deviceInfoMapper.selectByDeviceId(5L)).thenReturn(inserted);
        dispatcher.accept(channel, frame(0x02, heartbeatData()));
        verify(deviceInfoMapper).updateById(any(WeisensingDeviceInfoDO.class));
        verify(deviceInfoMapper, times(1)).insert(any(WeisensingDeviceInfoDO.class));
    }

    // ---------- 0x07 在离床 ----------

    @Test
    void bedStateFirstFrameBaselineThenChangeAlarms() {
        // 首帧仅建基线（无跳变告警）+ 0x72 确认
        dispatcher.accept(channel, frame(0x07, new byte[]{1}));
        assertThat(readOutbound().cmd()).isEqualTo(0x72);
        assertThat(sentProperties().get(0)).containsEntry("isBed", 1);
        verifyNoInteractions(alarmMapper);

        // 跳变：在床 → 离床 → OFF_BED
        dispatcher.accept(channel, frame(0x07, new byte[]{0}));
        ArgumentCaptor<WeisensingAlarmRecordDO> captor = ArgumentCaptor.forClass(WeisensingAlarmRecordDO.class);
        verify(alarmMapper).insert(captor.capture());
        assertThat(captor.getValue().getAlarmType()).isEqualTo(WeisensingAlarmRecordDO.ALARM_TYPE_OFF_BED);

        // 状态保持：不重复告警
        dispatcher.accept(channel, frame(0x07, new byte[]{0}));
        verify(alarmMapper, times(1)).insert(any(WeisensingAlarmRecordDO.class));

        // 跳变回来：离床 → 在床 → ON_BED
        dispatcher.accept(channel, frame(0x07, new byte[]{1}));
        verify(alarmMapper, times(2)).insert(any(WeisensingAlarmRecordDO.class));
        ArgumentCaptor<WeisensingAlarmRecordDO> second = ArgumentCaptor.forClass(WeisensingAlarmRecordDO.class);
        verify(alarmMapper, times(2)).insert(second.capture());
        assertThat(second.getAllValues().get(1).getAlarmType()).isEqualTo(WeisensingAlarmRecordDO.ALARM_TYPE_ON_BED);
    }

    // ---------- 0x0C / 0x0F 呼叫与 SOS ----------

    @Test
    void callAndSosAlarms() {
        dispatcher.accept(channel, frame(0x0C, new byte[]{0x01}));
        dispatcher.accept(channel, frame(0x0F, new byte[]{0x01}));

        ArgumentCaptor<WeisensingAlarmRecordDO> captor = ArgumentCaptor.forClass(WeisensingAlarmRecordDO.class);
        verify(alarmMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues().get(0).getAlarmType()).isEqualTo(WeisensingAlarmRecordDO.ALARM_TYPE_CALL);
        assertThat(captor.getAllValues().get(0).getAlarmLevel()).isEqualTo(1);
        assertThat(captor.getAllValues().get(1).getAlarmType()).isEqualTo(WeisensingAlarmRecordDO.ALARM_TYPE_SOS);
        assertThat(captor.getAllValues().get(1).getAlarmLevel()).isEqualTo(2); // SOS 紧急

        List<Map<String, Object>> properties = sentProperties();
        assertThat(properties.get(0)).containsEntry("call", 1);
        assertThat(properties.get(1)).containsEntry("sos", 1);
    }

    // ---------- 0x01 设备信息 ----------

    @Test
    void deviceInfoUpsert() {
        when(deviceInfoMapper.selectByDeviceId(5L)).thenReturn(null);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(0xD2); out.write(0x02); out.write(0x96); out.write(0x49); // SC LE
        out.writeBytes("20250601".getBytes(StandardCharsets.US_ASCII));
        out.write(0x63); out.write(0x26);
        byte[] wifiMac = new byte[18];
        System.arraycopy("AA:BB:CC:DD:EE:FF".getBytes(StandardCharsets.US_ASCII), 0, wifiMac, 0, 17);
        out.writeBytes(wifiMac);
        byte[] btMac = new byte[18];
        System.arraycopy("11:22:33:44:55:66".getBytes(StandardCharsets.US_ASCII), 0, btMac, 0, 17);
        out.writeBytes(btMac);
        out.write(0x01); out.write(0x20);
        out.writeBytes("89860123456789012345".getBytes(StandardCharsets.US_ASCII));
        out.write(0x01); out.write(0x01); out.write(0x00); out.write(0x01); out.write(0x00);
        out.writeBytes("192.168.1.66".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("255.255.255.0".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("192.168.1.1".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00);
        dispatcher.accept(channel, frame(0x01, out.toByteArray()));

        ArgumentCaptor<WeisensingDeviceInfoDO> captor = ArgumentCaptor.forClass(WeisensingDeviceInfoDO.class);
        verify(deviceInfoMapper).insert(captor.capture());
        WeisensingDeviceInfoDO inserted = captor.getValue();
        assertThat(inserted.getProductionDate()).isEqualTo("20250601");
        assertThat(inserted.getWifiMac()).isEqualTo("AA:BB:CC:DD:EE:FF");
        assertThat(inserted.getWifiIp()).isEqualTo("192.168.1.66");
        assertThat(inserted.getWifiSsid()).isNull(); // 0x01 不含 ssid
        assertThat(inserted.getServerAddress()).isNull(); // 0x01 不含服务器指向
        verifyNoInteractions(alarmMapper);
        // 0x01 同时是 0x61 查询命令的应答 → markAcked（§5.5-5）
        verify(commandService).markAcked(eq(5L), eq(0x01), any());
    }

    // ---------- 三态门禁 ----------

    @Test
    void unknownInGraceFrameDropped() {
        when(deviceRegistry.resolve(SC)).thenReturn(new WeisensingDeviceRegistry.Result.UnknownInGrace(120_000L));
        dispatcher.accept(channel, frame(0x04, vitalData(1, 72, 16, 3, 0)));

        assertThat(readOutbound()).isNull();
        verifyNoInteractions(producer);
        verifyNoInteractions(alarmMapper);
        verifyNoInteractions(deviceInfoMapper);
        assertThat(dispatcher.getDroppedInGrace()).isEqualTo(1);
    }

    @Test
    void unknownExpiredClosesChannel() {
        when(deviceRegistry.resolve(SC)).thenReturn(new WeisensingDeviceRegistry.Result.UnknownExpired());
        dispatcher.accept(channel, frame(0x02, heartbeatData()));

        assertThat(channel.isOpen()).isFalse(); // D10：超期关连接防伪造占内存
        assertThat(readOutbound()).isNull();
        verifyNoInteractions(producer);
    }

    // ---------- 上下线 ----------

    @Test
    void onlineNotifiedOnceUntilDisconnect() {
        dispatcher.accept(channel, frame(0x03, new byte[0]));
        dispatcher.accept(channel, frame(0x03, new byte[0]));
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(1);

        dispatcher.onSessionClosed(SC);
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(2);
        // 断开触发 0x6A 断连旁证（§5.5）
        verify(commandService).markConnectionClosedAfterConfig(5L);

        // 重连首帧恢复上线
        channel = new EmbeddedChannel();
        dispatcher.accept(channel, frame(0x03, new byte[0]));
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(3);

        // 未上线的断开不重复发下线
        dispatcher.onSessionClosed(999L);
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(3);
    }

    @Test
    void sessionClosedSkipsOfflineWhenNewSessionActive() {
        // 2026-12-02 竞态修复 B：断开回调晚到时注册表已有活跃新连接（重连/顶替）→ 跳过 OFFLINE
        dispatcher.accept(channel, frame(0x03, new byte[0])); // 上线
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(1);

        EmbeddedChannel newChannel = new EmbeddedChannel();
        when(sessionRegistry.channel(SC)).thenReturn(newChannel);
        dispatcher.onSessionClosed(SC);
        // 不发 OFFLINE，也不触发 0x6A 断连旁证（防顶替连接误标改配 ACKED）
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(1);
        verify(commandService, never()).markConnectionClosedAfterConfig(anyLong());

        // 去重标记已被断开回调移除：新连接下一帧重新上线（自愈，不会卡离线）
        dispatcher.accept(newChannel, frame(0x03, new byte[0]));
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(2);
    }

    // ---------- 0x0A / 0x0B OTA（§6.1） ----------

    @Test
    void otaPackRequestRepliesOtaData() {
        byte[] otaData = new byte[8]; // 包号 4B BE + 切片 4B
        otaData[3] = 2;
        when(otaSessionService.handlePacketRequest(any(), any(WeisensingFrame.class))).thenReturn(otaData);
        dispatcher.accept(channel, frame(0x0A, new byte[]{0, 0, 0, 2, 0}));

        WeisensingFrame reply = readOutbound();
        assertThat(reply).isNotNull();
        assertThat(reply.cmd()).isEqualTo(0x68);
        assertThat(reply.data()).isEqualTo(otaData);
        assertThat(reply.scCode()).isEqualTo(SC);
        assertThat(readOutbound()).isNull(); // 仅一帧应答
    }

    @Test
    void otaPackRequestSilentWhenNoSession() {
        when(otaSessionService.handlePacketRequest(any(), any(WeisensingFrame.class))).thenReturn(null);
        dispatcher.accept(channel, frame(0x0A, new byte[]{0, 0, 0, 2, 0}));

        assertThat(readOutbound()).isNull(); // 校验链失败静默丢弃（协议无 NACK，§6.4）
    }

    @Test
    void otaUpgradeRequestDelegates() {
        byte[] payload = {0x00}; // WiFi
        dispatcher.accept(channel, frame(0x0B, payload));

        assertThat(readOutbound()).isNull(); // 是否回 0x66 由会话服务决定（本 mock 验证委托）
        ArgumentCaptor<WeisensingDeviceRegistry.DeviceIdentity> identityCaptor =
                ArgumentCaptor.forClass(WeisensingDeviceRegistry.DeviceIdentity.class);
        verify(otaSessionService).handleAnnounceRequest(identityCaptor.capture(), eq(payload));
        assertThat(identityCaptor.getValue().deviceId()).isEqualTo(5L);
    }

    @Test
    void heartbeatTriggersVersionObservation() {
        when(deviceInfoMapper.selectByDeviceId(5L)).thenReturn(null);
        dispatcher.accept(channel, frame(0x02, heartbeatData()));

        // AppVer 0x2663=9827（设备重启后首拍心跳携带新版本，§6.6）
        verify(otaSessionService).markVersionObserved(5L, 0x2663);
    }

    // ---------- 未接入命令 ----------

    @Test
    void unhandledCommandIsNoop() {
        dispatcher.accept(channel, frame(0x18, new byte[0])); // 0x18 应答帧：markAcked 委托命令服务

        assertThat(readOutbound()).isNull();
        assertThat(sentProperties()).isEmpty();
        verifyNoInteractions(alarmMapper);
        verifyNoInteractions(deviceInfoMapper);
        verify(commandService).markAcked(5L, 0x18, new byte[0]);
        // 仍发了上线通知（识别成功的首帧）
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(1);
    }

    @Test
    void vitalSignParseFailureStillAcks() {
        dispatcher.accept(channel, frame(0x04, new byte[2])); // 结构不足

        assertThat(readOutbound().cmd()).isEqualTo(0x67); // 解析失败也应答，防设备重发风暴
        assertThat(sentProperties()).isEmpty();
        verifyNoInteractions(alarmMapper);
    }

    // ---------- 实时事件发布（§5.4） ----------

    @Test
    void vitalSignPublishesRealtimeSignsEvent() {
        dispatcher.accept(channel, frame(0x04, vitalData(1, 72, 16, 3, 0)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> messageCaptor = ArgumentCaptor.forClass(Map.class);
        verify(realtimePublisher).publish(eq(IDENTITY), eq("signs"), eq("0x04"), messageCaptor.capture());
        assertThat(messageCaptor.getValue())
                .containsEntry("isBed", 1)
                .containsEntry("heartRate", 72)
                .containsKey("deviceTime");
    }

    @Test
    void alarmCooldownSkipsRealtimeEvent() {
        // 命中冷却的第二条告警：入库被跳过，实时事件也不发（与告警表同口径，§5.3）
        dispatcher.accept(channel, frame(0x0F, new byte[]{0x01}));
        clock.advanceMillis(30_000);
        dispatcher.accept(channel, frame(0x0F, new byte[]{0x01}));

        verify(realtimePublisher, times(1)).publish(eq(IDENTITY), eq("alarm"), eq("0x0F"), anyMap());
    }

    @Test
    void heartbeatAndBedStatePublishRealtimeEvents() {
        when(deviceInfoMapper.selectByDeviceId(5L)).thenReturn(null);
        dispatcher.accept(channel, frame(0x02, heartbeatData()));
        dispatcher.accept(channel, frame(0x07, new byte[]{1}));

        verify(realtimePublisher).publish(eq(IDENTITY), eq("heartbeat"), eq("0x02"), anyMap());
        verify(realtimePublisher).publish(eq(IDENTITY), eq("onbed"), eq("0x07"), anyMap());
    }

    // ---------- 消息元数据 ----------

    @Test
    void messageCarriesIdentityMetadata() {
        ArgumentCaptor<IotDeviceMessage> captor = ArgumentCaptor.forClass(IotDeviceMessage.class);
        dispatcher.accept(channel, frame(0x04, vitalData(1, 72, 16, 3, 0)));
        verify(producer, times(2)).sendDeviceMessage(captor.capture()); // ONLINE + property

        assertThat(captor.getAllValues()).allSatisfy(message -> {
            assertThat(message.getDeviceId()).isEqualTo(5L);
            assertThat(message.getTenantId()).isEqualTo(1L);
            assertThat(message.getServerId()).isEqualTo("weisensing-tcp");
            assertThat(message.getId()).isNotBlank();
        });
    }

    // ---------- 单帧异常不断会话 ----------

    @Test
    void singleFrameFailureDoesNotCloseChannel() {
        Mockito.doThrow(new RuntimeException("db down")).when(alarmMapper).insert(any(WeisensingAlarmRecordDO.class));
        dispatcher.accept(channel, frame(0x0F, new byte[]{0x01})); // 告警入库炸

        assertThat(channel.isOpen()).isTrue(); // 异常仅记日志，连接保持
        verify(producer, times(1)).sendDeviceMessage(any()); // 仅 ONLINE，property 未发出
        // 后续帧继续处理（未被毒化；0x03 不触碰告警表，无需重置 stub）
        dispatcher.accept(channel, frame(0x03, new byte[0]));
        assertThat(readOutbound()).isNotNull();
        assertThat(sentStateCount(IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod())).isEqualTo(1); // 0x03 不再发状态消息
    }

    /** 可推进的模拟时钟（告警冷却判定）。 */
    static final class MutableClock extends Clock {
        private Instant instant = Instant.ofEpochMilli(0);
        private final java.time.ZoneId zone = ZoneOffset.UTC;

        void advanceMillis(long millis) {
            instant = instant.plusMillis(millis);
        }

        @Override
        public java.time.ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
