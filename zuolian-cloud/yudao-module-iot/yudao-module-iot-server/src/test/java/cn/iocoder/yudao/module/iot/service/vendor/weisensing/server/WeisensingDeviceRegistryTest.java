package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * 设备识别注册表单测：已知缓存/宽限期三态/节流/超期/录入恢复/查库失败兜底（§5.2，D10）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（模拟时钟，无数据库）
 */
class WeisensingDeviceRegistryTest {

    private static final long SC = 1234567890L;

    private IotDeviceMapper mapper;
    private MutableClock clock;
    private WeisensingDeviceRegistry registry;

    @BeforeEach
    void setUp() {
        mapper = Mockito.mock(IotDeviceMapper.class);
        clock = new MutableClock();
        registry = new WeisensingDeviceRegistry();
        ReflectionTestUtils.setField(registry, "deviceMapper", mapper);
        registry.setClock(clock);
    }

    private static IotDeviceDO device() {
        IotDeviceDO device = IotDeviceDO.builder().id(5L).build();
        device.setTenantId(1L);
        return device;
    }

    @Test
    void knownDeviceResolvedAndCached() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(device());
        WeisensingDeviceRegistry.Result first = registry.resolve(SC);
        assertThat(first).isInstanceOf(WeisensingDeviceRegistry.Result.Known.class);
        assertThat(((WeisensingDeviceRegistry.Result.Known) first).identity().deviceId()).isEqualTo(5L);
        assertThat(((WeisensingDeviceRegistry.Result.Known) first).identity().tenantId()).isEqualTo(1L);
        // TTL 60s 内重复解析不再查库
        registry.resolve(SC);
        registry.resolve(SC);
        Mockito.verify(mapper, times(1)).selectWeisensingBySc(anyString());
    }

    @Test
    void knownCacheExpiryTriggersRequery() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(device());
        registry.resolve(SC);
        clock.advanceMillis(61_000); // 超过 60s TTL
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.Known.class);
        Mockito.verify(mapper, times(2)).selectWeisensingBySc(anyString());
    }

    @Test
    void unknownScEntersGrace() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(null);
        WeisensingDeviceRegistry.Result result = registry.resolve(SC);
        assertThat(result).isInstanceOf(WeisensingDeviceRegistry.Result.UnknownInGrace.class);
        assertThat(((WeisensingDeviceRegistry.Result.UnknownInGrace) result).remainingMillis())
                .isEqualTo(120_000L);
    }

    @Test
    void gracePeriodRecheckThrottled() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(null);
        registry.resolve(SC);
        clock.advanceMillis(3_000); // 重查间隔 5s 内
        registry.resolve(SC);
        Mockito.verify(mapper, times(1)).selectWeisensingBySc(anyString());
    }

    @Test
    void graceExpiryReturnsExpired() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(null);
        registry.resolve(SC);
        clock.advanceMillis(121_000); // 超过宽限期 120s
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.UnknownExpired.class);
        assertThat(registry.getExpiredCount()).isEqualTo(1);
    }

    @Test
    void deviceRegisteredDuringGraceRecovers() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(null);
        registry.resolve(SC);
        clock.advanceMillis(6_000); // 到重查时间
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(device());
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.Known.class);
    }

    @Test
    void negativeCachePreventsDbHammer() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(null);
        registry.resolve(SC);
        clock.advanceMillis(121_000); // 宽限期过
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.UnknownExpired.class);
        clock.advanceMillis(10_000); // 负缓存 60s 内
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.UnknownExpired.class);
        Mockito.verify(mapper, times(2)).selectWeisensingBySc(anyString()); // 首查 + 超期一次
    }

    @Test
    void invalidateClearsCaches() {
        when(mapper.selectWeisensingBySc(anyString())).thenReturn(device());
        registry.resolve(SC);
        registry.invalidate(SC);
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.Known.class);
        Mockito.verify(mapper, times(2)).selectWeisensingBySc(anyString());
    }

    @Test
    void lookupFailureTreatedAsGrace() {
        when(mapper.selectWeisensingBySc(anyString())).thenThrow(new RuntimeException("db down"));
        // 查库失败不误杀：按宽限处理
        assertThat(registry.resolve(SC)).isInstanceOf(WeisensingDeviceRegistry.Result.UnknownInGrace.class);
    }

    /** 可推进的模拟时钟。 */
    static final class MutableClock extends Clock {
        private Instant instant = Instant.ofEpochMilli(0);
        private final ZoneId zone = ZoneOffset.UTC;

        void advanceMillis(long millis) {
            instant = instant.plusMillis(millis);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
