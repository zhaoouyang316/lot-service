package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 云帆设备识别注册表：IMEI → 设备身份（deviceId/tenantId/productId）快照 + 产品 yunfan 校验（05 §3.1）。
 *
 * <p>镜像 {@code WeisensingDeviceRegistry}，但 MQTT 适配：维森 TCP 三态（Known/UnknownInGrace/UnknownExpired）
 * 用于「宽限期过关闭连接防伪造占内存」；云帆为共享 EMQX 通配订阅，无每设备连接可关，故简化为
 * {@link Optional} 二态（命中/未命中）+ 负缓存节流（未知 IMEI 不刷库）。设备先上电后录入场景由
 * 负缓存 TTL + Admin 录入 {@link #invalidate} 恢复（与维森宽限期同目的，不同机制）.
 *
 * <p>查库节流：已知身份缓存 TTL；未知 IMEI 负缓存 TTL 内不重查。命中直连设备（selectYunfanByImei 已过滤
 * device_type=0）后仍校验产品 protocolType=yunfan（IOT-18 隔离：防 IMEI 命名空间撞入维森/标准直连设备）.
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotDeviceMapper（iot_device：device_type=0 + external_device_id=IMEI）、IotProductMapper（protocolType=yunfan 校验）
 * config: yudao.iot.yunfan.known-cache-seconds / negative-cache-seconds
 * state: 进程内存快照（重启重建，无跨进程语义，IOT-12）；设备身份事实在 iot_device 表
 * idempotency: resolve 幂等；重复查库由节流控制
 * failure: 查库异常按未命中处理（不误杀真实设备，计数供观测 IOT-16）
 * verification: YunfanDeviceRegistryTest（模拟时钟 + 假 mapper）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Component
public class YunfanDeviceRegistry {

    /** 设备身份（业务处理所需最小集；productId 供实时 event 外层，imei 供 supplierDeviceId）. */
    public record DeviceIdentity(Long deviceId, Long tenantId, Long productId, String imei) {
    }

    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private IotProductMapper productMapper;

    /** 已知身份缓存 TTL（秒）. */
    @Value("${yudao.iot.yunfan.known-cache-seconds:60}")
    private int knownCacheSeconds = 60;
    /** 未知 IMEI 负缓存 TTL（秒，防设备未录入反复刷库；录入后 invalidate 立即恢复）. */
    @Value("${yudao.iot.yunfan.negative-cache-seconds:60}")
    private int negativeCacheSeconds = 60;

    private final Map<String, CachedIdentity> knownCache = new ConcurrentHashMap<>();
    /** imei → 上次查库毫秒（负缓存节流）. */
    private final Map<String, Long> unknownCache = new ConcurrentHashMap<>();
    /** 查库失败计数（监控/告警，IOT-16）. */
    private final AtomicLong lookupFailures = new AtomicLong();
    private Clock clock = Clock.systemDefaultZone();

    /** 测试注入时钟. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    public long getLookupFailures() {
        return lookupFailures.get();
    }

    /**
     * 解析 IMEI → 设备身份（命中且产品 yunfan 才返回；未命中/非云帆/查库失败返回 empty）.
     *
     * <p>采集器对 empty 结果丢弃报文（不入库、不发布），与维森宽限期丢弃同目的.
     */
    public Optional<DeviceIdentity> resolve(String imei) {
        if (imei == null || imei.isBlank()) {
            return Optional.empty();
        }
        long now = clock.millis();
        CachedIdentity cached = knownCache.get(imei);
        if (cached != null) {
            if (now < cached.expireAtMillis) {
                return Optional.of(cached.identity);
            }
            knownCache.remove(imei);
        }
        Long lastLookup = unknownCache.get(imei);
        if (lastLookup != null && now - lastLookup < negativeCacheSeconds * 1000L) {
            return Optional.empty(); // 负缓存期内不查库（防未知 IMEI 刷库）
        }
        IotDeviceDO device = lookup(imei);
        if (device == null) {
            unknownCache.put(imei, now);
            return Optional.empty();
        }
        // IOT-18 隔离：IMEI 命中直连设备后仍须确认产品 protocolType=yunfan，防混入维森/标准直连
        if (!isYunfanProduct(device.getProductId())) {
            unknownCache.put(imei, now);
            log.warn("[云帆设备识别产品非yunfan] imei={} productId={}（丢弃，IOT-18）", imei, device.getProductId());
            return Optional.empty();
        }
        unknownCache.remove(imei);
        DeviceIdentity identity = new DeviceIdentity(device.getId(), device.getTenantId(), device.getProductId(), imei);
        knownCache.put(imei, new CachedIdentity(identity, now + knownCacheSeconds * 1000L));
        return Optional.of(identity);
    }

    /** 录入/删除设备后主动失效缓存（Admin 录入入口调用，加快「先上电后录入」恢复）. */
    public void invalidate(String imei) {
        if (imei == null) {
            return;
        }
        knownCache.remove(imei);
        unknownCache.remove(imei);
    }

    private boolean isYunfanProduct(Long productId) {
        if (productId == null) {
            return false;
        }
        IotProductDO product = productMapper.selectById(productId);
        return product != null && YunfanThingModelSyncService.PROTOCOL_TYPE.equals(product.getProtocolType());
    }

    private IotDeviceDO lookup(String imei) {
        try {
            // 业务线程池无租户上下文：忽略租户隔离按 IMEI 直查（与维森/Android OTA 同模式）；
            // 设备事实租户由 DeviceIdentity 快照携带，后续业务在 TenantUtils.execute 内执行
            return TenantUtils.executeIgnore(() -> deviceMapper.selectYunfanByImei(imei));
        } catch (Exception e) {
            lookupFailures.incrementAndGet();
            log.warn("[云帆设备识别查库失败] imei={} type={}", imei, e.getClass().getSimpleName());
            return null; // 按未命中处理，不误杀
        }
    }

    private record CachedIdentity(DeviceIdentity identity, long expireAtMillis) {
    }
}