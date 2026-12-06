package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingCommandLogDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingCommandLogMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingOtaSessionMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 下行命令编排单测：幂等门禁/OTA 互斥/下发状态/应答匹配/0x6A 断连旁证/超时分级重试/payload 布局（§5.5/§6.5）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class WeisensingCommandServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final long SC = 1234567890L;

    private WeisensingCommandLogMapper commandLogMapper;
    private WeisensingOtaSessionMapper otaSessionMapper;
    private IotDeviceMapper deviceMapper;
    private WeisensingSessionRegistry sessionRegistry;
    private WeisensingCommandService service;

    @BeforeEach
    void setUp() {
        commandLogMapper = Mockito.mock(WeisensingCommandLogMapper.class);
        otaSessionMapper = Mockito.mock(WeisensingOtaSessionMapper.class);
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        sessionRegistry = Mockito.mock(WeisensingSessionRegistry.class);
        service = new WeisensingCommandService();
        ReflectionTestUtils.setField(service, "commandLogMapper", commandLogMapper);
        ReflectionTestUtils.setField(service, "otaSessionMapper", otaSessionMapper);
        ReflectionTestUtils.setField(service, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(service, "sessionRegistry", sessionRegistry);

        IotDeviceDO device = IotDeviceDO.builder().id(DEVICE_ID)
                .externalDeviceId(String.valueOf(SC)).build();
        device.setTenantId(1L); // tenantId 在父类 TenantBaseDO，builder 不含父类字段
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(device);
        when(commandLogMapper.insert(any(WeisensingCommandLogDO.class))).thenAnswer(inv -> {
            WeisensingCommandLogDO record = inv.getArgument(0);
            record.setId(100L);
            return 1;
        });
    }

    // ---------- 下发 ----------

    @Test
    void dispatchOnlineWritesSent() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);

        Long id = service.dispatch(DEVICE_ID, 0x75, new byte[0]);

        assertThat(id).isEqualTo(100L);
        ArgumentCaptor<WeisensingCommandLogDO> insertCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).insert(insertCaptor.capture());
        WeisensingCommandLogDO inserted = insertCaptor.getValue();
        assertThat(inserted.getCommand()).isEqualTo(0x75);
        assertThat(inserted.getCommandName()).isEqualTo("远程重启");
        assertThat(inserted.getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_PENDING);
        assertThat(inserted.getRetryCount()).isZero();

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getValue().getId()).isEqualTo(100L);
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_SENT);

        ArgumentCaptor<WeisensingFrame> frameCaptor = ArgumentCaptor.forClass(WeisensingFrame.class);
        verify(sessionRegistry).send(eq(SC), frameCaptor.capture());
        assertThat(frameCaptor.getValue().cmd()).isEqualTo(0x75);
        assertThat(frameCaptor.getValue().scCode()).isEqualTo(SC);
    }

    @Test
    void dispatchOfflineMarksFailed() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(false);

        service.dispatch(DEVICE_ID, 0x64, new byte[0]);

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_FAILED);
        assertThat(updateCaptor.getValue().getError()).isEqualTo("设备离线");
    }

    @Test
    void dispatchUnknownDeviceRejected() {
        when(deviceMapper.selectById(999L)).thenReturn(null);
        assertThatThrownBy(() -> service.dispatch(999L, 0x75, new byte[0]))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_003_000L)); // DEVICE_NOT_EXISTS
        verifyNoInteractions(commandLogMapper);
    }

    // ---------- 幂等门禁 ----------

    @Test
    void idempotentGateRejectsDuplicate() {
        when(commandLogMapper.selectUnfinished(DEVICE_ID, 0x75))
                .thenReturn(new WeisensingCommandLogDO());

        assertThatThrownBy(() -> service.dispatch(DEVICE_ID, 0x75, new byte[0]))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_015_000L)); // WEISENSING_COMMAND_IN_PROGRESS
        verify(commandLogMapper, never()).insert(any(WeisensingCommandLogDO.class));
    }

    // ---------- OTA 互斥门禁（§6.5） ----------

    @Test
    void otaMutexRejectsDestructiveCommands() {
        when(otaSessionMapper.selectInProgressByDeviceId(DEVICE_ID))
                .thenReturn(WeisensingOtaSessionDO.builder().id(7L).deviceId(DEVICE_ID)
                        .status(WeisensingOtaSessionDO.STATUS_TRANSFERRING).build());
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);

        // 破坏性命令 0x75/0x6A/0x6B/0x7C 全部拦截
        for (int cmd : new int[]{0x75, 0x6A, 0x6B, 0x7C}) {
            assertThatThrownBy(() -> service.dispatch(DEVICE_ID, cmd, new byte[0]))
                    .isInstanceOfSatisfying(ServiceException.class, e ->
                            assertThat(e.getCode()).isEqualTo(1_050_015_001L)); // WEISENSING_OTA_IN_PROGRESS
        }
        verify(commandLogMapper, never()).insert(any(WeisensingCommandLogDO.class));

        // 非破坏性命令（0x61 查询）不受互斥影响
        service.dispatch(DEVICE_ID, 0x61, new byte[0]);
        verify(commandLogMapper, times(1)).insert(any(WeisensingCommandLogDO.class));
    }

    // ---------- 应答匹配（§5.5-5） ----------

    @Test
    void markAckedMatchesLatestSent() {
        when(commandLogMapper.selectLatestSent(DEVICE_ID, 0x75))
                .thenReturn(WeisensingCommandLogDO.builder().id(100L).command(0x75)
                        .status(WeisensingCommandLogDO.STATUS_SENT).build());

        service.markAcked(DEVICE_ID, 0x08, new byte[]{0x01});

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        WeisensingCommandLogDO update = updateCaptor.getValue();
        assertThat(update.getId()).isEqualTo(100L);
        assertThat(update.getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_ACKED);
        assertThat(update.getAckPayloadHex()).isEqualTo("01");
        assertThat(update.getAckTime()).isNotNull();
    }

    @Test
    void markAckedNoopWithoutPendingSent() {
        when(commandLogMapper.selectLatestSent(DEVICE_ID, 0x75)).thenReturn(null);

        service.markAcked(DEVICE_ID, 0x08, new byte[0]); // 无待答命令：静默

        verify(commandLogMapper, never()).updateById(any(WeisensingCommandLogDO.class));
    }

    @Test
    void markAckedUnknownCommandNoop() {
        service.markAcked(DEVICE_ID, 0x04, new byte[0]); // 0x04 非应答帧

        verifyNoInteractions(commandLogMapper);
    }

    // ---------- 0x6A 断连旁证（§5.5） ----------

    @Test
    void connectionClosedAfterConfigMarksAckedWithNote() {
        when(commandLogMapper.selectLatestSent(DEVICE_ID, 0x6A))
                .thenReturn(WeisensingCommandLogDO.builder().id(100L).command(0x6A)
                        .status(WeisensingCommandLogDO.STATUS_SENT).build());

        service.markConnectionClosedAfterConfig(DEVICE_ID);

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        WeisensingCommandLogDO update = updateCaptor.getValue();
        assertThat(update.getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_ACKED);
        assertThat(update.getError())
                .isEqualTo(WeisensingCommandLogDO.ERROR_CONNECTION_CLOSED_AFTER_CONFIG);
    }

    @Test
    void connectionClosedWithoutConfigCommandNoop() {
        when(commandLogMapper.selectLatestSent(DEVICE_ID, 0x6A)).thenReturn(null);

        service.markConnectionClosedAfterConfig(DEVICE_ID);

        verify(commandLogMapper, never()).updateById(any(WeisensingCommandLogDO.class));
    }

    // ---------- 超时扫描（§5.5-4 分级重试） ----------

    private static WeisensingCommandLogDO sentRecord(int command, int retryCount, long ageSeconds) {
        WeisensingCommandLogDO record = WeisensingCommandLogDO.builder()
                .id(100L).deviceId(DEVICE_ID).command(command)
                .status(WeisensingCommandLogDO.STATUS_SENT)
                .retryCount(retryCount)
                .build();
        record.setUpdateTime(LocalDateTime.now().minusSeconds(ageSeconds)); // updateTime 在父类 BaseDO
        return record;
    }

    @Test
    void timeoutRetriesQueryCommand() {
        when(commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT))
                .thenReturn(List.of(sentRecord(0x61, 0, 35)));
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);

        service.scanTimeouts();

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        // 查询类（0x61）重试 1 次：retryCount+1 且不置终态（新一轮等待）
        assertThat(updateCaptor.getValue().getRetryCount()).isEqualTo(1);
        assertThat(updateCaptor.getValue().getStatus()).isNull();
    }

    @Test
    void timeoutRebootGoesFinalWithoutRetry() {
        when(commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT))
                .thenReturn(List.of(sentRecord(0x75, 0, 35)));

        service.scanTimeouts();

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        // 0x75 重启不自动重试（0x08 已答但超时误判会造成二次重启，§5.5）
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_TIMEOUT);
        verify(sessionRegistry, never()).send(eq(SC), any(WeisensingFrame.class));
    }

    @Test
    void timeoutRetryExhaustedGoesFinal() {
        when(commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT))
                .thenReturn(List.of(sentRecord(0x61, 1, 35))); // 额度已用尽
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);

        service.scanTimeouts();

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_TIMEOUT);
    }

    @Test
    void timeoutRetryWhenOfflineGoesFinal() {
        when(commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT))
                .thenReturn(List.of(sentRecord(0x61, 0, 35)));
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(false); // 离线

        service.scanTimeouts();

        ArgumentCaptor<WeisensingCommandLogDO> updateCaptor = ArgumentCaptor.forClass(WeisensingCommandLogDO.class);
        verify(commandLogMapper).updateById(updateCaptor.capture());
        // 重发失败（设备离线）不浪费重试额度：直接 TIMEOUT
        assertThat(updateCaptor.getValue().getStatus()).isEqualTo(WeisensingCommandLogDO.STATUS_TIMEOUT);
    }

    @Test
    void freshSentNotScanned() {
        when(commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT))
                .thenReturn(List.of(sentRecord(0x61, 0, 5))); // 未超时

        service.scanTimeouts();

        verify(commandLogMapper, never()).updateById(any(WeisensingCommandLogDO.class));
    }

    // ---------- payload 布局 ----------

    private byte[] sentFrameData(int cmd) {
        ArgumentCaptor<WeisensingFrame> frameCaptor = ArgumentCaptor.forClass(WeisensingFrame.class);
        verify(sessionRegistry, times(1)).send(eq(SC), frameCaptor.capture());
        assertThat(frameCaptor.getValue().cmd()).isEqualTo(cmd);
        return frameCaptor.getValue().data();
    }

    @Test
    void setServerAddressPayloadLayout() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);
        service.setServerAddress(DEVICE_ID, "example.invalid", 48092);

        byte[] data = sentFrameData(0x6A);
        // host\0 ; PORT(2B 大端)（与 0x02 心跳回显结构对称，联调核对）
        byte[] expected = new java.io.ByteArrayOutputStream() {{
            writeBytes("example.invalid".getBytes(StandardCharsets.US_ASCII));
            write(0x00); write(';');
            write(0xBB); write(0xDC); // 48092
        }}.toByteArray();
        assertThat(data).isEqualTo(expected);
    }

    @Test
    void setWifiPayloadLayout() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);
        service.setWifi(DEVICE_ID, "HOME", "pass1234");

        byte[] data = sentFrameData(0x6B);
        // SSID\0 ; 密码\0（联调核对）
        byte[] expected = new java.io.ByteArrayOutputStream() {{
            writeBytes("HOME".getBytes(StandardCharsets.US_ASCII));
            write(0x00); write(';');
            writeBytes("pass1234".getBytes(StandardCharsets.US_ASCII));
            write(0x00);
        }}.toByteArray();
        assertThat(data).isEqualTo(expected);
    }

    @Test
    void timeSyncPayloadLayout() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);
        service.timeSync(DEVICE_ID);

        byte[] data = sentFrameData(0x64);
        assertThat(data).hasSize(14);
        assertThat(new String(data, StandardCharsets.US_ASCII)).matches("\\d{14}");
    }

    @Test
    void setIpModePayloadLayout() {
        when(sessionRegistry.send(eq(SC), any(WeisensingFrame.class))).thenReturn(true);
        service.setIpMode(DEVICE_ID, 1);

        byte[] data = sentFrameData(0x7C);
        assertThat(data).containsExactly(1);
    }
}
