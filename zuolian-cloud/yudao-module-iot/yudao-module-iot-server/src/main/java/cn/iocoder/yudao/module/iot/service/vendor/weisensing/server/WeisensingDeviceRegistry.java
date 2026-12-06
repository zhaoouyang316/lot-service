package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 维森设备识别注册表：SC → 设备身份（deviceId/tenantId）快照 + 未知 SC 宽限期（§5.2，D10）。
 *
 * <p>三态解析：{@link Known}（白名单命中，业务可处理）/ {@link UnknownInGrace}（宽限期内，
 * 「设备先上电、后台后录入」场景——丢弃业务帧等待录入生效）/ {@link UnknownExpired}（宽限期过，
 * 调用方应关闭连接防伪造占内存，D10）。
 *
 * <p>查库节流：已知身份缓存 TTL；未知 SC 宽限期内每 5s 重查一次（录入生效即恢复处理，§12-Q7：
 * 设备网络良好时 10s 内重连，宽限期设计充裕），超期后负缓存 60s 防重连刷库。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotDeviceMapper（iot_device：device_type=0 直连设备 + external_device_id=SC，私有 TCP 直连 48092 与中物云链路天然隔离，IOT-18）
 * config: yudao.iot.weisensing.unknown-sc-grace-seconds / known-cache-seconds / unknown-recheck-seconds / negative-cache-seconds
 * state: 进程内存快照（重启重建，无跨进程语义）；设备身份事实在 iot_device 表
 * idempotency: resolve 幂等；重复查库由节流控制
 * failure: 查库异常按 UnknownInGrace 宽限处理（不误杀真实设备）
 * verification: WeisensingDeviceRegistryTest（模拟时钟 + 假 mapper）
 */
@Slf4j
@Component
public class WeisensingDeviceRegistry {

    /** 设备身份（业务处理所需最小集；productId 供实时 event 外层，§5.4）。 */
    public record DeviceIdentity(Long deviceId, Long tenantId, Long productId, String scCode) {
    }

    /** 解析结果三态。 */
    public sealed interface Result {
        record Known(DeviceIdentity identity) implements Result {
        }

        record UnknownInGrace(long remainingMillis) implements Result {
        }

        record UnknownExpired() implements Result {
        }
    }

    @Resource
    private IotDeviceMapper deviceMapper;

    /** 未知 SC 宽限期（D10 拍板 120s）。 */
    @Value("${yudao.iot.weisensing.unknown-sc-grace-seconds:120}")
    private int graceSeconds = 120;
    /** 已知身份缓存 TTL（秒）。 */
    @Value("${yudao.iot.weisensing.known-cache-seconds:60}")
    private int knownCacheSeconds = 60;
    /** 宽限期内未知 SC 重查间隔（秒）。 */
    @Value("${yudao.iot.weisensing.unknown-recheck-seconds:5}")
    private int recheckSeconds = 5;
    /** 宽限期过后的负缓存时长（秒，防设备重连反复刷库）。 */
    @Value("${yudao.iot.weisensing.negative-cache-seconds:60}")
    private int negativeCacheSeconds = 60;

    private final Map<Long, CachedIdentity> knownCache = new ConcurrentHashMap<>();
    private final Map<Long, UnknownTracking> unknownCache = new ConcurrentHashMap<>();
    /** 宽限期超期触发计数（监控/告警，IOT-16）。 */
    private final AtomicLong expiredCount = new AtomicLong();
    private Clock clock = Clock.systemDefaultZone();

    /** 测试注入时钟。 */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    public long getExpiredCount() {
        return expiredCount.get();
    }

    /** 解析 SC 三态（见类注释）。 */
    public Result resolve(long sc) {
        long now = clock.millis();
        CachedIdentity cached = knownCache.get(sc);
        if (cached != null) {
            if (now < cached.expireAtMillis) {
                return new Result.Known(cached.identity);
            }
            knownCache.remove(sc);
        }
        UnknownTracking unknown = unknownCache.get(sc);
        boolean needLookup = true;
        if (unknown != null) {
            boolean inGrace = now - unknown.firstSeenMillis < graceSeconds * 1000L;
            if (!inGrace) {
                if (now - unknown.lastLookupMillis < negativeCacheSeconds * 1000L) {
                    expiredCount.incrementAndGet();
                    return new Result.UnknownExpired(); // 宽限期过 + 负缓存期内：关连接
                }
                // 负缓存过期：允许再查一次（期间可能已被录入）
            } else if (now - unknown.lastLookupMillis < recheckSeconds * 1000L) {
                // 宽限期内重查节流：不查库直接宽限
                return new Result.UnknownInGrace(graceSeconds * 1000L - (now - unknown.firstSeenMillis));
            }
            needLookup = true;
        }
        if (needLookup) {
            IotDeviceDO device = lookup(sc);
            if (device != null) {
                unknownCache.remove(sc);
                DeviceIdentity identity = new DeviceIdentity(device.getId(), device.getTenantId(),
                        device.getProductId(), String.valueOf(sc));
                knownCache.put(sc, new CachedIdentity(identity, now + knownCacheSeconds * 1000L));
                return new Result.Known(identity);
            }
            if (unknown == null) {
                unknownCache.put(sc, new UnknownTracking(now, now));
                log.info("[维森未知SC进入宽限期] sc={}，{}s 内录入即恢复处理（§5.2 D10）", sc, graceSeconds);
                return new Result.UnknownInGrace(graceSeconds * 1000L);
            }
            unknownCache.put(sc, new UnknownTracking(unknown.firstSeenMillis, now));
            boolean inGrace = now - unknown.firstSeenMillis < graceSeconds * 1000L;
            if (!inGrace) {
                expiredCount.incrementAndGet();
            }
            return inGrace
                    ? new Result.UnknownInGrace(graceSeconds * 1000L - (now - unknown.firstSeenMillis))
                    : new Result.UnknownExpired();
        }
        return new Result.UnknownInGrace(graceSeconds * 1000L);
    }

    /** 录入/删除设备后主动失效缓存（Admin 录入入口调用，加快「先到后录」恢复）。 */
    public void invalidate(long sc) {
        knownCache.remove(sc);
        unknownCache.remove(sc);
    }

    private IotDeviceDO lookup(long sc) {
        try {
            // 业务线程池无租户上下文：忽略租户隔离按 SC 直查（与 Android OTA 组件同模式）；
            // 设备事实租户由 Known 快照携带，后续业务在 TenantUtils.execute 内执行
            return TenantUtils.executeIgnore(() -> deviceMapper.selectWeisensingBySc(String.valueOf(sc)));
        } catch (Exception e) {
            log.warn("[维森设备识别查库失败] sc={} type={}", sc, e.getClass().getSimpleName());
            return null; // 按宽限处理，不误杀
        }
    }

    private record CachedIdentity(DeviceIdentity identity, long expireAtMillis) {
    }

    private record UnknownTracking(long firstSeenMillis, long lastLookupMillis) {
    }
}
