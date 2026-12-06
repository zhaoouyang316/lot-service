package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.Objects;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * Shared Redis records validated external push reception (not internal state messages).
 * Called serially by the connection lease owner; no additional scheduler or external command.
 * State changes use the device service/cache invalidation; ordinary devices are excluded.
 * Restart retains timestamps; legacy online rows fall back to onlineTime. Unit tests cover
 * timeout/recovery/isolation; real standalone deployment remains to be verified.
 */
@Slf4j
@Service
public class IotThirdPartyOfflineService {
    static final Duration TIMEOUT = Duration.ofMinutes(15);
    @Resource private StringRedisTemplate redis;
    @Resource private IotDeviceService deviceService;
    private Clock clock = Clock.systemDefaultZone();

    private String key(IotDeviceDO d) {
        return "iot:third-party:presence:" + d.getTenantId() + ":" + d.getId();
    }

    /** Caller validates topic/device, rejects retained/duplicate/invalid packets first. */
    public void record(IotDeviceDO d) {
        if (!Objects.equals(d.getDeviceType(), 3)) return;
        redis.opsForValue().set(key(d), Long.toString(clock.millis()));
        if (!Objects.equals(d.getState(), IotDeviceStateEnum.ONLINE.getState())) {
            deviceService.updateDeviceState(d, IotDeviceStateEnum.ONLINE.getState());
            log.info("[三方设备恢复在线] tenant={} device={}，收到有效推送", d.getTenantId(), d.getId());
        }
    }

    public void checkProduct(Long productId, java.util.function.BooleanSupplier ownsLease) {
        for (IotDeviceDO d : deviceService.getDeviceListByProductId(productId)) {
            if (!ownsLease.getAsBoolean()) return;
            if (!Objects.equals(d.getDeviceType(), 3)
                    || !Objects.equals(d.getState(), IotDeviceStateEnum.ONLINE.getState())) continue;
            String value = redis.opsForValue().get(key(d));
            Long last = null;
            try { if (value != null) last = Long.parseLong(value); }
            catch (NumberFormatException e) { log.warn("三方设备上报时间无效 device={}", d.getId()); continue; }
            // Existing online rows may predate this feature. Never age an unactivated row from creation time.
            if (last == null && d.getOnlineTime() != null)
                last = d.getOnlineTime().atZone(clock.getZone()).toInstant().toEpochMilli();
            if (last != null && clock.millis() - last >= TIMEOUT.toMillis()
                    && ownsLease.getAsBoolean()) {
                deviceService.updateDeviceState(d, IotDeviceStateEnum.OFFLINE.getState());
                log.info("[三方设备离线] tenant={} device={}，15分钟无有效推送", d.getTenantId(), d.getId());
            }
        }
    }
}
