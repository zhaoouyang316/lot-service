package cn.iocoder.yudao.module.guard.service.voip;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import jakarta.annotation.Resource;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * VOIP 未接兜底任务：双端都失联（崩溃/断网/回调丢失）时闭合通话状态机。
 * 呼叫中超过 guard.voip.no-answer-timeout（默认 60s）无任何事件 → 置未接听（end_reason=4）。
 *
 * <p>[IOT-DEPLOY]
 * owner: guard-server（单一执行权：本 sweeper 是唯一写入方，UPDATE 带状态谓词幂等，多实例重复执行也收敛）
 * modes: integrated, standalone（随 guard 生命周期运行；不依赖 XXL-Job/infra_job —— 项目调度规范）
 * config: guard.voip.enabled + no-answer-timeout + scan-interval（外置可调）
 * state: 状态在 guard_voip_call 表，无内存状态；重启不丢（超时行由下次扫描补闭合）
 * idempotency: UPDATE status=10 谓词幂等；闭合后不再触发
 * failure: 单次扫描异常仅告警不中断调度
 * verification: 编译通过；超时闭合行为待重启后联调验证（U5）
 */
@Component
@ConditionalOnProperty(prefix = "guard.voip", name = "enabled", havingValue = "true")
public class GuardVoipNoAnswerSweeper implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(GuardVoipNoAnswerSweeper.class);
    @Resource private GuardVoipRepository repo;
    @Resource private GuardVoipProperties props;
    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    @Override
    public void start() {
        long interval = Math.max(5, props.getScanInterval().toSeconds());
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "guard-voip-noanswer");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::sweepOnce, interval, interval, TimeUnit.SECONDS);
        running = true;
        log.info("[guard-voip] 未接兜底任务已启动：间隔{}s，超时{}s", interval, props.getNoAnswerTimeout().toSeconds());
    }
    private void sweepOnce() {
        try {
            int closed = repo.sweepNoAnswer((int) props.getNoAnswerTimeout().toSeconds());
            if (closed > 0) log.info("[guard-voip] 未接兜底：闭合{}通超时通话", closed);
        } catch (Exception e) {
            log.warn("[guard-voip] 未接兜底扫描失败（下次重试）", e);
        }
    }
    @Override
    public void stop() {
        running = false;
        if (scheduler != null) scheduler.shutdownNow();
    }
    @Override
    public boolean isRunning() { return running; }
}
