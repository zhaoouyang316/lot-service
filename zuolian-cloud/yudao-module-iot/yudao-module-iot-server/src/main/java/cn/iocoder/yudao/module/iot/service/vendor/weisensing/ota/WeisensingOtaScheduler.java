package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 维森 OTA 会话超时扫描调度器（§6.3 超时族：PENDING 24h / ANNOUNCED·COMPLETE 30min / TRANSFERRING 兜底）。
 *
 * <p>生命周期与 TCP 服务器同源开关（weisensing.server.enabled）：连接层停用时无 0x0A/0x0B 输入，
 * 会话冻结但扫描保留终态收敛（PENDING 超时仍可判 FAILED）——因此仅跟随总开关，与命令扫描器一致。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * config: yudao.iot.weisensing.server.enabled / ota-scan-interval-seconds
 * verification: WeisensingOtaSessionServiceTest（scanTimeouts 语义）；本类为薄调度壳
 */
@Slf4j
@Component
public class WeisensingOtaScheduler implements SmartLifecycle {

    @Value("${yudao.iot.weisensing.server.enabled:true}")
    private boolean enabled;

    /** 扫描间隔（秒；OTA 超时均为分钟/小时级，30s 粒度足够）。 */
    @Value("${yudao.iot.weisensing.ota-scan-interval-seconds:30}")
    private int scanIntervalSeconds = 30;

    @Resource
    private WeisensingOtaSessionService otaSessionService;

    private volatile boolean running;
    private ScheduledExecutorService executor;

    @Override
    public boolean isAutoStartup() {
        return enabled;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void start() {
        if (running || !enabled) {
            return;
        }
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "weisensing-ota-scan");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::scanSafely, scanIntervalSeconds, scanIntervalSeconds, TimeUnit.SECONDS);
        log.info("[维森OTA超时扫描启动] 每 {}s 扫描一次（PENDING {}h / ANNOUNCED·COMPLETE {}min / TRANSFERRING 兜底）",
                scanIntervalSeconds, "ota-pending-timeout-hours", "ota-session-timeout-minutes");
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
    }

    private void scanSafely() {
        try {
            otaSessionService.scanTimeouts();
        } catch (Exception e) {
            // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
            log.error("[维森OTA超时扫描失败]", e);
        }
    }
}
