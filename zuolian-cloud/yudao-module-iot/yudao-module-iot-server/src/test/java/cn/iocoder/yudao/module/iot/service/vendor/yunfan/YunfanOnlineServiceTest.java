package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 云帆在线判定服务单测（01 §4 / 05 §3.3）：presence 外置/恢复在线/15分钟超时/onlineTime 回退/租约单一执行权/类型隔离。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖 + 固定 Clock，无 Spring 上下文）
 */
class YunfanOnlineServiceTest {

    private static final Long PRODUCT_ID = 88L;
    private static final Long DEVICE_ID = 5L;
    private static final Long TENANT_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-11-14T12:00:00Z");
    private static final String KEY = "iot:yunfan:presence:" + TENANT_ID + ":" + DEVICE_ID;
    private static final Integer ONLINE = IotDeviceStateEnum.ONLINE.getState();
    private static final Integer OFFLINE = IotDeviceStateEnum.OFFLINE.getState();

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private IotDeviceService deviceService;
    private YunfanOnlineService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = Mockito.mock(StringRedisTemplate.class);
        valueOps = Mockito.mock(ValueOperations.class);
        deviceService = Mockito.mock(IotDeviceService.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        service = new YunfanOnlineService();
        ReflectionTestUtils.setField(service, "redis", redis);
        ReflectionTestUtils.setField(service, "deviceService", deviceService);
        ReflectionTestUtils.setField(service, "clock", Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static IotDeviceDO device(Integer deviceType, Integer state) {
        IotDeviceDO d = IotDeviceDO.builder().id(DEVICE_ID).deviceType(deviceType).state(state).build();
        d.setTenantId(TENANT_ID); // TenantBaseDO 父类字段不在 @Builder 内，setter 补
        return d;
    }

    // ---------- record ----------

    @Test
    void recordNonDirectIgnored() {
        service.record(device(3, OFFLINE));

        verifyNoInteractions(deviceService);
        verify(valueOps, never()).set(anyString(), anyString());
    }

    @Test
    void recordDirectOfflineRecoversOnline() {
        service.record(device(0, OFFLINE));

        verify(valueOps).set(eq(KEY), eq(Long.toString(NOW.toEpochMilli())));
        verify(deviceService).updateDeviceState(any(IotDeviceDO.class), eq(ONLINE));
    }

    @Test
    void recordDirectOnlineOnlyRefreshesPresence() {
        service.record(device(0, ONLINE));

        verify(valueOps).set(eq(KEY), anyString());
        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    // ---------- checkProduct ----------

    @Test
    void checkNotOwnerReturnsImmediately() {
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(device(0, ONLINE)));

        service.checkProduct(PRODUCT_ID, () -> false);

        verify(valueOps, never()).get(anyString());
        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    @Test
    void checkTimedOutMarksOffline() {
        IotDeviceDO d = device(0, ONLINE);
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn(Long.toString(NOW.minusSeconds(16 * 60).toEpochMilli()));

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(deviceService).updateDeviceState(d, OFFLINE);
    }

    @Test
    void checkRecentPresenceStaysOnline() {
        IotDeviceDO d = device(0, ONLINE);
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn(Long.toString(NOW.minusSeconds(60).toEpochMilli()));

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    @Test
    void checkNoPresenceFallsBackToOnlineTimeTimeout() {
        IotDeviceDO d = device(0, ONLINE);
        d.setOnlineTime(LocalDateTime.ofInstant(NOW.minusSeconds(20 * 60), ZoneOffset.UTC));
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn(null);

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(deviceService).updateDeviceState(d, OFFLINE);
    }

    @Test
    void checkNoPresenceRecentOnlineTimeStays() {
        IotDeviceDO d = device(0, ONLINE);
        d.setOnlineTime(LocalDateTime.ofInstant(NOW.minusSeconds(60), ZoneOffset.UTC));
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn(null);

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    @Test
    void checkNonDirectOrOfflineSkipped() {
        IotDeviceDO thirdParty = device(3, ONLINE);
        IotDeviceDO offline = device(0, OFFLINE);
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(thirdParty, offline));

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(valueOps, never()).get(anyString());
        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    @Test
    void checkInvalidPresenceSkipped() {
        IotDeviceDO d = device(0, ONLINE);
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn("not-a-number");

        service.checkProduct(PRODUCT_ID, () -> true);

        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }

    @Test
    void checkLeaseLostBeforeUpdateSkipsOffline() {
        IotDeviceDO d = device(0, ONLINE);
        when(deviceService.getDeviceListByProductId(PRODUCT_ID)).thenReturn(List.of(d));
        when(valueOps.get(KEY)).thenReturn(Long.toString(NOW.minusSeconds(16 * 60).toEpochMilli()));
        // 循环入口持锁(true)，更新前失锁(false)：IOT-13 单一执行权，不得置离线
        AtomicInteger calls = new AtomicInteger();

        service.checkProduct(PRODUCT_ID, () -> calls.incrementAndGet() == 1);

        verify(deviceService, never()).updateDeviceState(any(IotDeviceDO.class), any());
    }
}