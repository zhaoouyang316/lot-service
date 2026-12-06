package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 维森命令超时扫描调度器（§5.5-4：@5s 扫描 SENT 无应答 → 分级重试或 TIMEOUT）。
 *
 * <p>生命周期与 TCP 服务器同源开关（weisensing.server.enabled）：连接层禁用时命令链路整体停摆，
 * 无扫描必要。单实例持有（IOT-13，TCP 会话在进程内存）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * config: yudao.iot.weisensing.server.enabled / command-scan-interval-seconds
 * verification: WeisensingCommandServiceTest（scanTimeouts 语义）；本类为薄调度壳
 */
@Slf4j
@Component
public class WeisensingCommandScheduler implements SmartLifecycle {

    @Value("${yudao.iot.weisensing.server.enabled:true}")
    private boolean enabled;

    /** 扫描间隔（秒，设计定 5s）。 */
    @Value("${yudao.iot.weisensing.command-scan-interval-seconds:5}")
    private int scanIntervalSeconds = 5;

    @Resource
    private WeisensingCommandService commandService;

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
            Thread thread = new Thread(r, "weisensing-cmd-scan");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::scanSafely, scanIntervalSeconds, scanIntervalSeconds, TimeUnit.SECONDS);
        log.info("[维森命令超时扫描启动] 每 {}s 扫描一次（超时 {}s，分级重试 §5.5）",
                scanIntervalSeconds, "yudao.iot.weisensing.command-timeout-seconds");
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
            commandService.scanTimeouts();
        } catch (Exception e) {
            // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
            log.error("[维森命令超时扫描失败]", e);
        }
    }
}
