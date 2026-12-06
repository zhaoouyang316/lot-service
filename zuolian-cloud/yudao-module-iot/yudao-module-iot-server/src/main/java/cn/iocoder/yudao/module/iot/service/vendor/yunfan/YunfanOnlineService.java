package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * 云帆 FDV6-W 在线判定服务（自补，镜像 {@code IotThirdPartyOfflineService}，01 §4 / 05 §3.3）。
 *
 * <p>presence 时间戳外置 Redis（key=iot:yunfan:presence:{tenant}:{deviceId}，IOT-12），重启不丢；
 * device.state 由本服务唯一维护：收到有效上行即恢复 ONLINE，15 分钟无上行置 OFFLINE。
 * 采集器收到报文先校验 topic/IMEI/产品（Registry），拒绝 retained/重复/非法后才调 {@link #record}；
 * {@link #checkProduct} 由采集器租约 owner 串行调用，非 owner 立即退出（IOT-13 单一执行权，禁裸 @Scheduled）。
 *
 * <p>调用方须仅传入云帆产品（protocolType=yunfan）；deviceType=0 守卫 + 独立 presence 命名空间与维森/中物云隔离。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: StringRedisTemplate（presence 外置）、IotDeviceService.updateDeviceState/getDeviceListByProductId
 * state: presence 时间戳外置 Redis；device.state 落 iot_device（经 deviceService 缓存失效）
 * idempotency: record 重复调用仅刷新时间戳；checkProduct 仅对 ONLINE 且超时设备置 OFFLINE，幂等
 * failure: 时间戳非法跳过该设备；历史在线行无 presence 时回退 onlineTime，不从创建时间老化
 * verification: YunfanOnlineServiceTest（超时/恢复/隔离/租约）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Service
public class YunfanOnlineService {

    static final Duration TIMEOUT = Duration.ofMinutes(15);

    @Resource
    private StringRedisTemplate redis;
    @Resource
    private IotDeviceService deviceService;
    private Clock clock = Clock.systemDefaultZone();

    private String key(IotDeviceDO d) {
        return "iot:yunfan:presence:" + d.getTenantId() + ":" + d.getId();
    }

    /** 采集器收到有效上行后调用（调用方先校验 topic/设备/产品，拒绝 retained/重复/非法报文）。 */
    public void record(IotDeviceDO d) {
        if (!Objects.equals(d.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())) {
            return;
        }
        redis.opsForValue().set(key(d), Long.toString(clock.millis()));
        if (!Objects.equals(d.getState(), IotDeviceStateEnum.ONLINE.getState())) {
            deviceService.updateDeviceState(d, IotDeviceStateEnum.ONLINE.getState());
            log.info("[云帆设备恢复在线] tenant={} device={}，收到有效上行", d.getTenantId(), d.getId());
        }
    }

    /** 由采集器租约 owner 串行调用；遍历产品下设备，超时置 OFFLINE（非 owner 立即退出，IOT-13）。 */
    public void checkProduct(Long productId, BooleanSupplier ownsLease) {
        for (IotDeviceDO d : deviceService.getDeviceListByProductId(productId)) {
            if (!ownsLease.getAsBoolean()) {
                return;
            }
            if (!Objects.equals(d.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                    || !Objects.equals(d.getState(), IotDeviceStateEnum.ONLINE.getState())) {
                continue;
            }
            String value = redis.opsForValue().get(key(d));
            Long last = null;
            try {
                if (value != null) {
                    last = Long.parseLong(value);
                }
            } catch (NumberFormatException e) {
                log.warn("[云帆设备上报时间无效] device={}", d.getId());
                continue;
            }
            // 历史在线行可能早于本功能；无 presence 时回退 onlineTime，绝不从创建时间老化未激活行
            if (last == null && d.getOnlineTime() != null) {
                last = d.getOnlineTime().atZone(clock.getZone()).toInstant().toEpochMilli();
            }
            if (last != null && clock.millis() - last >= TIMEOUT.toMillis() && ownsLease.getAsBoolean()) {
                deviceService.updateDeviceState(d, IotDeviceStateEnum.OFFLINE.getState());
                log.info("[云帆设备离线] tenant={} device={}，15分钟无有效上行", d.getTenantId(), d.getId());
            }
        }
    }
}