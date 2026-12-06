package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingOtaSessionMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import io.netty.channel.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * OTA 升级会话状态机单测（§6.3/§6.4/§6.6）：发起/0x0B 触发/0x0A 逐包应答/版本验证/取消/超时族。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class WeisensingOtaSessionServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final long SC = 1234567890L;
    private static final Long FIRMWARE_ID = 11L;
    private static final WeisensingDeviceRegistry.DeviceIdentity IDENTITY =
            new WeisensingDeviceRegistry.DeviceIdentity(DEVICE_ID, 1L, 88L, String.valueOf(SC));

    private WeisensingOtaSessionMapper otaSessionMapper;
    private WeisensingFirmwareMapper firmwareMapper;
    private IotDeviceMapper deviceMapper;
    private WeisensingFirmwareCache firmwareCache;
    private WeisensingSessionRegistry sessionRegistry;
    private WeisensingOtaSessionService service;

    @BeforeEach
    void setUp() {
        otaSessionMapper = Mockito.mock(WeisensingOtaSessionMapper.class);
        firmwareMapper = Mockito.mock(WeisensingFirmwareMapper.class);
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        firmwareCache = Mockito.mock(WeisensingFirmwareCache.class);
        sessionRegistry = Mockito.mock(WeisensingSessionRegistry.class);
        service = new WeisensingOtaSessionService();
        ReflectionTestUtils.setField(service, "otaSessionMapper", otaSessionMapper);
        ReflectionTestUtils.setField(service, "firmwareMapper", firmwareMapper);
        ReflectionTestUtils.setField(service, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(service, "firmwareCache", firmwareCache);
        ReflectionTestUtils.setField(service, "sessionRegistry", sessionRegistry);

        when(firmwareMapper.selectById(FIRMWARE_ID)).thenReturn(firmware());
        IotDeviceDO device = IotDeviceDO.builder().id(DEVICE_ID)
                .externalDeviceId(String.valueOf(SC)).build();
        device.setTenantId(1L); // tenantId 在父类 TenantBaseDO，builder 不含父类字段
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(device);
        when(otaSessionMapper.insert(any(WeisensingOtaSessionDO.class))).thenAnswer(inv -> {
            WeisensingOtaSessionDO record = inv.getArgument(0);
            record.setId(100L);
            return 1;
        });
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);
    }

    private static WeisensingFirmwareDO firmware() {
        return WeisensingFirmwareDO.builder()
                .id(FIRMWARE_ID).versionRaw(0x2663).versionText("2026.11.03")
                .filePath("test.bin").fileSize(100).packSize(30).packNum(4)
                .status(WeisensingFirmwareDO.STATUS_ENABLED).build();
    }

    private static WeisensingOtaSessionDO session(String status, int currentPack, int totalPack) {
        WeisensingOtaSessionDO session = WeisensingOtaSessionDO.builder()
                .id(100L).deviceId(DEVICE_ID).firmwareId(FIRMWARE_ID)
                .triggerMode(WeisensingOtaSessionDO.TRIGGER_MANUAL)
                .status(status).currentPack(currentPack).totalPack(totalPack)
                .retryCount(0).build();
        return session;
    }

    /** 0x0A 帧（包号 4B 大端 + 状态 1B 恒 0）。 */
    private static WeisensingFrame packRequestFrame(int packId) {
        byte[] data = ByteBuffer.allocate(5).putInt(packId).put((byte) 0).array();
        return new WeisensingFrame(SC, System.currentTimeMillis() / 1000, 0x0A, data);
    }

    // ---------- 发起（Admin API） ----------

    @Test
    void startSessionOnlineAnnouncesImmediately() {
        when(sessionRegistry.channel(SC)).thenReturn(mock(Channel.class));

        Long id = service.startSession(DEVICE_ID, FIRMWARE_ID);

        assertThat(id).isEqualTo(100L);
        ArgumentCaptor<WeisensingOtaSessionDO> insertCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).insert(insertCaptor.capture());
        WeisensingOtaSessionDO inserted = insertCaptor.getValue();
        assertThat(inserted.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_PENDING);
        assertThat(inserted.getCurrentPack()).isEqualTo(-1); // 尚未应答任何包
        assertThat(inserted.getTotalPack()).isEqualTo(4);
        assertThat(inserted.getTriggerMode()).isEqualTo(WeisensingOtaSessionDO.TRIGGER_MANUAL);

        // 0x66：PackNum 4B 大端
        ArgumentCaptor<WeisensingFrame> frameCaptor = ArgumentCaptor.forClass(WeisensingFrame.class);
        verify(sessionRegistry).send(eq(SC), frameCaptor.capture());
        assertThat(frameCaptor.getValue().cmd()).isEqualTo(0x66);
        assertThat(frameCaptor.getValue().data()).isEqualTo(ByteBuffer.allocate(4).putInt(4).array());

        // ANNOUNCED + startTime
        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_ANNOUNCED);
        assertThat(update.getStartTime()).isNotNull();
    }

    @Test
    void startSessionOfflineStaysPending() {
        when(sessionRegistry.channel(SC)).thenReturn(null); // 设备离线

        service.startSession(DEVICE_ID, FIRMWARE_ID);

        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
        verify(sessionRegistry, never()).send(anyLong(), any(WeisensingFrame.class));
    }

    @Test
    void startSessionRejectsActiveSession() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4));

        assertThatThrownBy(() -> service.startSession(DEVICE_ID, FIRMWARE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_015_001L)); // WEISENSING_OTA_IN_PROGRESS
        verify(otaSessionMapper, never()).insert(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void startSessionRejectsDisabledFirmware() {
        WeisensingFirmwareDO disabled = firmware();
        disabled.setStatus(WeisensingFirmwareDO.STATUS_DISABLED);
        when(firmwareMapper.selectById(FIRMWARE_ID)).thenReturn(disabled);

        assertThatThrownBy(() -> service.startSession(DEVICE_ID, FIRMWARE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_015_002L)); // WEISENSING_FIRMWARE_NOT_ENABLED
        verifyNoInteractions(otaSessionMapper);
    }

    @Test
    void startSessionRejectsMissingDevice() {
        when(deviceMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> service.startSession(999L, FIRMWARE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_003_000L)); // DEVICE_NOT_EXISTS
        verifyNoInteractions(otaSessionMapper);
    }

    // ---------- 0x0B 主动请求升级（§6.1） ----------

    @Test
    void announceRequestWifiTriggersPendingSession() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_PENDING))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_PENDING, -1, 4));
        when(otaSessionMapper.countByStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING)).thenReturn(3L);

        service.handleAnnounceRequest(IDENTITY, new byte[]{0x00}); // 00 WiFi

        verify(sessionRegistry).send(eq(SC), any(WeisensingFrame.class));
        verify(otaSessionMapper).updateById(any(WeisensingOtaSessionDO.class)); // ANNOUNCED
    }

    @Test
    void announceRequest4gIgnored() {
        service.handleAnnounceRequest(IDENTITY, new byte[]{0x01}); // 01 4G：仅 WiFi 支持 OTA

        verifyNoInteractions(otaSessionMapper);
        verifyNoInteractions(sessionRegistry);
    }

    @Test
    void announceRequestWithoutTaskSilent() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_PENDING))
                .thenReturn(null);

        service.handleAnnounceRequest(IDENTITY, new byte[]{0x00});

        verify(sessionRegistry, never()).send(anyLong(), any(WeisensingFrame.class));
        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void announceRequestOverConcurrencyLimitStaysPending() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_PENDING))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_PENDING, -1, 4));
        when(otaSessionMapper.countByStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING)).thenReturn(50L);

        service.handleAnnounceRequest(IDENTITY, new byte[]{0x00});

        verify(sessionRegistry, never()).send(anyLong(), any(WeisensingFrame.class));
        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void announceRequestEmptyPayloadIgnored() {
        service.handleAnnounceRequest(IDENTITY, new byte[0]);

        verifyNoInteractions(otaSessionMapper);
    }

    // ---------- 0x0A 请求固件包（§6.4） ----------

    @Test
    void packetRequestFirstPackTransitionsTransferring() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_ANNOUNCED, -1, 4));
        byte[] slice = new byte[30];
        slice[0] = 0x55;
        when(firmwareCache.slice(any(WeisensingFirmwareDO.class), eq(0))).thenReturn(slice);

        byte[] data = service.handlePacketRequest(IDENTITY, packRequestFrame(0));

        // 0x68 DATA：包号 4B 大端 + 切片
        assertThat(data).hasSize(34);
        assertThat(data[0]).isZero();
        assertThat(data[3]).isZero();
        assertThat(data[4]).isEqualTo((byte) 0x55);

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_TRANSFERRING);
        assertThat(update.getCurrentPack()).isZero(); // -1 → 0 前进
    }

    @Test
    void packetRequestLastPackCompletes() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4));
        when(firmwareCache.slice(any(WeisensingFirmwareDO.class), eq(3))).thenReturn(new byte[10]);

        byte[] data = service.handlePacketRequest(IDENTITY, packRequestFrame(3));

        assertThat(data).hasSize(14); // 4B 包号 + 尾包 10B
        assertThat(data[3]).isEqualTo((byte) 3);

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_COMPLETE);
        assertThat(updateCaptor.getValue().getCurrentPack()).isEqualTo(3);
    }

    @Test
    void packetRequestRepeatPackIncrementsRetry() {
        WeisensingOtaSessionDO transferring = session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4);
        transferring.setRetryCount(1);
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(transferring);
        when(firmwareCache.slice(any(WeisensingFirmwareDO.class), eq(1))).thenReturn(new byte[30]);

        assertThat(service.handlePacketRequest(IDENTITY, packRequestFrame(1))).isNotNull();

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isNull(); // 无状态变化
        assertThat(update.getRetryCount()).isEqualTo(2); // 同包重复请求观测
        assertThat(update.getCurrentPack()).isNull(); // 进度不回退
    }

    @Test
    void packetRequestInvalidPackIdSilent() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4));

        assertThat(service.handlePacketRequest(IDENTITY, packRequestFrame(4))).isNull(); // 越界

        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
        verifyNoInteractions(firmwareCache);
    }

    @Test
    void packetRequestNoSessionSilent() {
        // COMPLETE/终态后到达的 0x0A 静默丢弃（§6.4）
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(null);

        assertThat(service.handlePacketRequest(IDENTITY, packRequestFrame(0))).isNull();

        verifyNoInteractions(firmwareCache);
        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void packetRequestMissingFirmwareSilent() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4));
        when(firmwareMapper.selectById(FIRMWARE_ID)).thenReturn(null);

        assertThat(service.handlePacketRequest(IDENTITY, packRequestFrame(0))).isNull();

        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void packetRequestSliceFailureLeavesStateUntouched() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(eq(DEVICE_ID), any(String[].class)))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 2, 4));
        when(firmwareCache.slice(any(WeisensingFirmwareDO.class), eq(3))).thenReturn(null);

        assertThat(service.handlePacketRequest(IDENTITY, packRequestFrame(3))).isNull();

        // 状态不推进：设备重试同包，续传不受影响
        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void packetRequestTruncatedPayloadSilent() {
        assertThat(service.handlePacketRequest(IDENTITY,
                new WeisensingFrame(SC, 1, 0x0A, new byte[3]))).isNull();

        verifyNoInteractions(otaSessionMapper);
    }

    // ---------- 版本观测（§6.6） ----------

    @Test
    void versionObservedMatchVerifies() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_COMPLETE))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_COMPLETE, 3, 4));

        service.markVersionObserved(DEVICE_ID, 0x2663); // == firmware.versionRaw

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_VERIFIED);
        assertThat(update.getFinishTime()).isNotNull();
        assertThat(update.getError()).isNull();
    }

    @Test
    void versionObservedMismatchFails() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_COMPLETE))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_COMPLETE, 3, 4));

        service.markVersionObserved(DEVICE_ID, 0x1111);

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_FAILED);
        assertThat(update.getError()).contains("4369").contains("9827"); // 0x1111 / 0x2663 十进制
        assertThat(update.getFinishTime()).isNotNull();
    }

    @Test
    void versionObservedWithoutCompleteSessionNoop() {
        when(otaSessionMapper.selectLatestByDeviceIdAndStatuses(DEVICE_ID,
                WeisensingOtaSessionDO.STATUS_COMPLETE))
                .thenReturn(null);

        service.markVersionObserved(DEVICE_ID, 0x2663);

        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void versionObservedNullVersionNoop() {
        service.markVersionObserved(DEVICE_ID, null); // 0x01/0x02 字段缺失常态

        verifyNoInteractions(otaSessionMapper);
    }

    // ---------- 取消（§6.3） ----------

    @Test
    void cancelActiveSessionCancelled() {
        when(otaSessionMapper.selectById(100L))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_ANNOUNCED, -1, 4));

        service.cancel(100L);

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper).updateById(updateCaptor.capture());
        WeisensingOtaSessionDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingOtaSessionDO.STATUS_CANCELLED);
        assertThat(update.getFinishTime()).isNotNull();
    }

    @Test
    void cancelTerminalSessionRejected() {
        when(otaSessionMapper.selectById(100L))
                .thenReturn(session(WeisensingOtaSessionDO.STATUS_VERIFIED, 3, 4));

        assertThatThrownBy(() -> service.cancel(100L))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_015_003L)); // WEISENSING_OTA_SESSION_FINISHED
        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }

    @Test
    void cancelMissingSessionRejected() {
        when(otaSessionMapper.selectById(100L)).thenReturn(null);

        assertThatThrownBy(() -> service.cancel(100L))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_015_003L));
    }

    // ---------- 超时扫描（§6.3 超时族） ----------

    private static WeisensingOtaSessionDO agedSession(String status, long ageHours, long ageMinutes) {
        WeisensingOtaSessionDO session = session(status, 0, 4);
        session.setCreateTime(LocalDateTime.now().minusHours(ageHours)); // PENDING 基准
        session.setUpdateTime(LocalDateTime.now().minusMinutes(ageMinutes)); // 其余状态基准
        return session;
    }

    @Test
    void scanTimeoutsFailsStaleSessions() {
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_PENDING))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_PENDING, 25, 0)));
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_ANNOUNCED))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_ANNOUNCED, 0, 31)));
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_TRANSFERRING, 0, 25 * 60))); // 基准 update_time
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_COMPLETE))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_COMPLETE, 0, 31)));

        service.scanTimeouts();

        ArgumentCaptor<WeisensingOtaSessionDO> updateCaptor = ArgumentCaptor.forClass(WeisensingOtaSessionDO.class);
        verify(otaSessionMapper, times(4)).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getAllValues())
                .extracting(WeisensingOtaSessionDO::getStatus)
                .containsOnly(WeisensingOtaSessionDO.STATUS_FAILED);
        assertThat(updateCaptor.getAllValues())
                .extracting(WeisensingOtaSessionDO::getError)
                .allSatisfy(error -> assertThat(error).isNotBlank());
        assertThat(updateCaptor.getAllValues())
                .allSatisfy(update -> assertThat(update.getFinishTime()).isNotNull());
    }

    @Test
    void scanTimeoutsSkipsFreshSessions() {
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_PENDING))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_PENDING, 1, 0))); // 1h < 24h
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_ANNOUNCED))
                .thenReturn(List.of(agedSession(WeisensingOtaSessionDO.STATUS_ANNOUNCED, 0, 5))); // 5min < 30min
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING))
                .thenReturn(List.of());
        when(otaSessionMapper.selectListByStatus(WeisensingOtaSessionDO.STATUS_COMPLETE))
                .thenReturn(null);

        service.scanTimeouts();

        verify(otaSessionMapper, never()).updateById(any(WeisensingOtaSessionDO.class));
    }
}
