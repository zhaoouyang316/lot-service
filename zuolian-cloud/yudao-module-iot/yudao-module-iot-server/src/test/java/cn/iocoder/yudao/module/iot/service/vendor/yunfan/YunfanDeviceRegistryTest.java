package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * 云帆设备识别注册表单测（05 §3.1）：已知缓存/负缓存节流/产品 yunfan 校验/录入恢复/查库失败兜底。
 *
 * <p>镜像 WeisensingDeviceRegistryTest（模拟时钟 + 假 mapper，无 Spring 上下文）；MQTT 二态（非 TCP 三态）.
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（模拟时钟，无数据库）
 */
class YunfanDeviceRegistryTest {

    private static final String IMEI = "860123456789012";

    private IotDeviceMapper deviceMapper;
    private IotProductMapper productMapper;
    private MutableClock clock;
    private YunfanDeviceRegistry registry;

    @BeforeEach
    void setUp() {
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        productMapper = Mockito.mock(IotProductMapper.class);
        clock = new MutableClock();
        registry = new YunfanDeviceRegistry();
        ReflectionTestUtils.setField(registry, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(registry, "productMapper", productMapper);
        registry.setClock(clock);
    }

    private static IotDeviceDO device() {
        IotDeviceDO device = IotDeviceDO.builder().id(5L).productId(88L).build();
        device.setTenantId(1L);
        return device;
    }

    private static IotProductDO product(String protocolType) {
        IotProductDO product = IotProductDO.builder().id(88L).protocolType(protocolType).build();
        product.setTenantId(1L);
        return product;
    }

    @Test
    void knownDeviceResolvedAndCached() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(device());
        when(productMapper.selectById(88L)).thenReturn(product("yunfan"));
        Optional<YunfanDeviceRegistry.DeviceIdentity> first = registry.resolve(IMEI);
        assertThat(first).isPresent();
        assertThat(first.get().deviceId()).isEqualTo(5L);
        assertThat(first.get().tenantId()).isEqualTo(1L);
        assertThat(first.get().imei()).isEqualTo(IMEI);
        // TTL 60s 内重复解析不再查库
        registry.resolve(IMEI);
        registry.resolve(IMEI);
        Mockito.verify(deviceMapper, times(1)).selectYunfanByImei(anyString());
    }

    @Test
    void knownCacheExpiryTriggersRequery() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(device());
        when(productMapper.selectById(88L)).thenReturn(product("yunfan"));
        registry.resolve(IMEI);
        clock.advanceMillis(61_000); // 超过 60s TTL
        assertThat(registry.resolve(IMEI)).isPresent();
        Mockito.verify(deviceMapper, times(2)).selectYunfanByImei(anyString());
    }

    @Test
    void unknownImeiNegativeCacheThrottle() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(null);
        assertThat(registry.resolve(IMEI)).isEmpty();
        clock.advanceMillis(3_000); // 负缓存 60s 内不重查
        assertThat(registry.resolve(IMEI)).isEmpty();
        Mockito.verify(deviceMapper, times(1)).selectYunfanByImei(anyString());
    }

    @Test
    void unknownRecoversAfterNegativeCacheExpiry() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(null);
        registry.resolve(IMEI);
        clock.advanceMillis(61_000); // 负缓存过期，期间已录入
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(device());
        when(productMapper.selectById(88L)).thenReturn(product("yunfan"));
        assertThat(registry.resolve(IMEI)).isPresent();
    }

    @Test
    void nonYunfanProductRejected() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(device());
        when(productMapper.selectById(88L)).thenReturn(product("weisensing")); // IOT-18 隔离
        assertThat(registry.resolve(IMEI)).isEmpty();
    }

    @Test
    void invalidateClearsCaches() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenReturn(device());
        when(productMapper.selectById(88L)).thenReturn(product("yunfan"));
        registry.resolve(IMEI);
        registry.invalidate(IMEI);
        assertThat(registry.resolve(IMEI)).isPresent();
        Mockito.verify(deviceMapper, times(2)).selectYunfanByImei(anyString());
    }

    @Test
    void lookupFailureTreatedAsUnknown() {
        when(deviceMapper.selectYunfanByImei(anyString())).thenThrow(new RuntimeException("db down"));
        assertThat(registry.resolve(IMEI)).isEmpty();
        assertThat(registry.getLookupFailures()).isEqualTo(1);
    }

    @Test
    void nullOrBlankImeiReturnsEmptyWithoutLookup() {
        assertThat(registry.resolve(null)).isEmpty();
        assertThat(registry.resolve("")).isEmpty();
        assertThat(registry.resolve("  ")).isEmpty();
        Mockito.verifyNoInteractions(deviceMapper);
    }

    /** 可推进的模拟时钟（镜像 WeisensingDeviceRegistryTest.MutableClock）. */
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