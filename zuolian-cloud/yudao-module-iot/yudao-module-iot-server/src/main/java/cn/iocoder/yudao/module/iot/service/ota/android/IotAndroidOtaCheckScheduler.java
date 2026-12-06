package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Android OTA 定时版本比对调度器
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * K5 决策：设备启动必查（version_report 即时触发）+ 每 24h 定时比对（本调度器）。
 * 独立扫描线程（范本 IotThirdPartyRecoveryScheduler），不依赖 XXL-Job、不改现有 IotOtaUpgradeJob；
 * Redis 租约 iot:ota:android:check-lease 保证多实例只有一个执行扫描。
 * 扫描范围：配置的 productKey 对应「Android 中控」产品下的在线设备，逐台触发
 * {@link IotAndroidOtaDispatchService#handleVersionReport}（落后则自动建任务并即时下发）。
 *
 * @author 芋道源码
 */
@Component
@Slf4j
public class IotAndroidOtaCheckScheduler implements SmartLifecycle {

    /**
     * Redis 租约键：定时比对调度单实例协调（与 MQTT 桥租约独立，桥故障不影响比对，反之亦然）
     */
    private static final String LEASE_KEY = "iot:ota:android:check-lease";

    private static final DefaultRedisScript<Long> RENEW =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1])==ARGV[1] then return"
                            + " redis.call('expire',KEYS[1],120) else return 0 end",
                    Long.class);
    private static final DefaultRedisScript<Long> RELEASE =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1])"
                            + " else return 0 end",
                    Long.class);

    @Resource
    private IotOtaProperties properties;
    @Resource
    private IotAndroidOtaDispatchService dispatchService;
    @Resource
    private IotProductMapper productMapper;
    @Resource
    private IotDeviceService deviceService;
    @Resource
    private StringRedisTemplate redis;

    private final String owner = UUID.randomUUID().toString();
    private volatile boolean running;
    private ScheduledExecutorService executor;

    @Override
    public boolean isAutoStartup() {
        return properties.isEnabled() && properties.getCheck().isEnabled();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.isEnabled() || !properties.getCheck().isEnabled()) {
            return;
        }
        Integer interval = properties.getCheck().getIntervalSeconds();
        if (interval == null || interval < 60) {
            throw new IllegalArgumentException("Android OTA 定时比对配置无效：interval-seconds 不能小于 60");
        }
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "iot-android-ota-check");
            thread.setDaemon(true);
            return thread;
        });
        // 首轮延迟 30 秒（等 MQTT 桥先连上，避免版本比对触发下发时桥未就绪），之后固定间隔
        executor.scheduleWithFixedDelay(this::scan, 30, interval, TimeUnit.SECONDS);
        log.info("[AndroidOTA定时比对启动] 每{}秒扫描一次（productKey({})）",
                interval, properties.getAndroid().getProductKey());
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(8, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try {
            redis.execute(RELEASE, List.of(LEASE_KEY), owner);
        } catch (Exception ignored) {
        }
    }

    private void scan() {
        if (!running) {
            return;
        }
        try {
            TenantUtils.executeIgnore(this::scan0);
        } catch (Exception e) {
            // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
            log.error("[scan][AndroidOTA定时比对失败]", e);
        }
    }

    private void scan0() {
        // 1. 租约协调：多实例仅一个执行
        boolean held = Boolean.TRUE.equals(redis.opsForValue()
                .setIfAbsent(LEASE_KEY, owner, java.time.Duration.ofSeconds(120)))
                || Long.valueOf(1L).equals(redis.execute(RENEW, List.of(LEASE_KEY), owner));
        if (!held) {
            return;
        }
        // 2. 查「Android 中控」产品（productKey 全局唯一，跨租户扫描）
        List<IotProductDO> products = productMapper.selectList(
                IotProductDO::getProductKey, properties.getAndroid().getProductKey());
        if (products.isEmpty()) {
            log.debug("[scan0][productKey({}) 未找到产品，跳过本轮比对]", properties.getAndroid().getProductKey());
            return;
        }
        // 3. 逐产品恢复租户上下文，扫描在线设备做版本比对
        for (IotProductDO product : products) {
            TenantUtils.execute(product.getTenantId(), () -> scanProduct(product));
        }
    }

    private void scanProduct(IotProductDO product) {
        List<IotDeviceDO> devices = deviceService.getDeviceListByProductId(product.getId());
        int onlineCount = 0;
        int upgradeCount = 0;
        for (IotDeviceDO device : devices) {
            if (IotDeviceStateEnum.isNotOnline(device.getState())
                    || !Objects.equals(device.getProductId(), product.getId())) {
                continue;
            }
            onlineCount++;
            try {
                // 落后的设备自动建任务并即时下发（含防重复：已有进行中记录则跳过）
                dispatchService.handleVersionReport(device, null);
                upgradeCount++;
            } catch (Exception e) {
                // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
                log.error("[scanProduct][deviceId({}) 定时版本比对失败]", device.getId(), e);
            }
        }
        if (onlineCount > 0) {
            log.info("[scanProduct][product({}/{}) 在线设备({}) 本轮完成比对]",
                    product.getId(), product.getProductKey(), onlineCount);
        }
    }

}
