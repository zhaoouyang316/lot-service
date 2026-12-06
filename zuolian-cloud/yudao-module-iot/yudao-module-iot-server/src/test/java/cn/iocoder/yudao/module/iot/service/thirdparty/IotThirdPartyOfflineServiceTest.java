package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.*;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class IotThirdPartyOfflineServiceTest {
    IotThirdPartyOfflineService service;
    IotDeviceService devices;
    ValueOperations<String,String> values;
    final long now = 1793340000000L;
    final String key = "iot:third-party:presence:1:90";
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        service = new IotThirdPartyOfflineService();
        devices = mock(IotDeviceService.class);
        var redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(service,"redis",redis);
        ReflectionTestUtils.setField(service,"deviceService",devices);
        ReflectionTestUtils.setField(service,"clock",Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC));
    }
    IotDeviceDO device(int type, int state) {
        var d = new IotDeviceDO().setId(90L).setProductId(31L).setDeviceType(type).setState(state);
        d.setTenantId(1L);return d;
    }
    @Test void expiresAtExactly15MinutesNotBefore() {
        var d=device(3,1);when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(d));
        when(values.get(key)).thenReturn(Long.toString(now-899999));
        service.checkProduct(31L, () -> true);verify(devices,never()).updateDeviceState(any(IotDeviceDO.class),anyInt());
        when(values.get(key)).thenReturn(Long.toString(now-900000));
        service.checkProduct(31L, () -> true);verify(devices).updateDeviceState(d,2);
    }
    @Test void validPushPersistsReceptionAndRecoversOfflineOrInactive() {
        for(int state:new int[]{0,2}) {
            var d=device(3,state);service.record(d);verify(devices).updateDeviceState(d,1);
        }
        verify(values,times(2)).set(key,Long.toString(now));
    }
    @Test void neverExpiresUnactivatedOfflineOrOrdinaryDevices() {
        when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(device(3,0),device(3,2),device(0,1)));
        service.checkProduct(31L, () -> true);service.record(device(0,1));
        verifyNoInteractions(values);verify(devices,never()).updateDeviceState(any(IotDeviceDO.class),anyInt());
    }
    @Test void restartUsesPersistedTimeAndLegacyOnlineTimeFallback() {
        var d=device(3,1).setOnlineTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(now-900000),ZoneOffset.UTC));
        when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(d));
        service.checkProduct(31L, () -> true);verify(devices).updateDeviceState(d,2);
        reset(devices);when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(d));
        when(values.get(key)).thenReturn(Long.toString(now-1000));
        service.checkProduct(31L, () -> true);verify(devices,never()).updateDeviceState(any(IotDeviceDO.class),anyInt());
    }
    @Test void onlinePushDoesNotRepeatedlyWriteStateAndCorruptTimeDoesNotInventOffline() {
        var d=device(3,1);service.record(d);
        when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(d));
        when(values.get(key)).thenReturn("invalid");service.checkProduct(31L, () -> true);
        verify(devices,never()).updateDeviceState(any(IotDeviceDO.class),anyInt());
    }
    @Test void leaseLossPreventsOfflineMutation() {
        var d=device(3,1);when(devices.getDeviceListByProductId(31L)).thenReturn(List.of(d));
        when(values.get(key)).thenReturn(Long.toString(now-900000));
        service.checkProduct(31L, () -> false);
        verifyNoInteractions(values);verify(devices,never()).updateDeviceState(any(IotDeviceDO.class),anyInt());
    }

}
