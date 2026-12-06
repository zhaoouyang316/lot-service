package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.*;
import static cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyRecoveryRegistry.Ready;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * Config yudao.iot.third-party.recovery.*; no infra/system server or external scheduler dependency.
 * Redis owns task/report/attempt/cooldown and command lock; memory only bounds local queued work.
 * Scan and HTTP workers are isolated from MQTT collector/lease renewals; no transparent command retry.
 * Tests use simulated time and clients; actual standalone topology/vendor recovery require acceptance.
 */
@Slf4j
@Component
public class IotThirdPartyRecoveryScheduler implements SmartLifecycle {
    @Resource private IotThirdPartyRecoveryRegistry registry;
    @Resource private IotDeviceMapper devices;
    @Resource private IotThirdPartyMonitoringService monitoring;
    @Value("${yudao.iot.third-party.recovery.enabled:true}") private boolean enabled = true;
    @Value("${yudao.iot.third-party.recovery.scan-interval-seconds:30}") private int interval = 30;
    @Value("${yudao.iot.third-party.recovery.workers:2}") private int workerCount = 2;
    @Value("${yudao.iot.third-party.recovery.queue-capacity:100}") private int capacity = 100;
    @Value("${yudao.iot.third-party.recovery.batch-size:100}") private int batchSize = 100;
    private volatile boolean running;
    private ScheduledExecutorService scans;
    private ExecutorService workers;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public boolean isRunning() { return running; }
    public boolean isAutoStartup() { return enabled; }
    public int getPhase() { return 1; } // Collector starts first and stops last.

    public synchronized void start() {
        if (running || !enabled) return;
        if (interval < 1 || workerCount < 1 || capacity < 1 || batchSize < 1 || batchSize > 1000)
            throw new IllegalArgumentException("三方恢复调度配置无效");
        scans = createScanExecutor();
        workers = createWorkers();
        running = true;
        registry.listen(this::onReady);
        scans.scheduleWithFixedDelay(this::scanAll,interval,interval,TimeUnit.SECONDS);
        registry.snapshots().forEach(this::onReady);
        log.info("[三方恢复调度启动] 每{}秒扫描，命令并发{}，无需打开页面",interval,workerCount);
    }
    ScheduledExecutorService createScanExecutor() {
        return Executors.newSingleThreadScheduledExecutor(r -> daemon(r,"iot-third-party-recovery-scan"));
    }
    ExecutorService createWorkers() {
        return new ThreadPoolExecutor(workerCount,workerCount,0,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity),r -> daemon(r,"iot-third-party-recovery-command"),
                new ThreadPoolExecutor.AbortPolicy());
    }
    private Thread daemon(Runnable r,String name) { var t=new Thread(null,r,name,0,false);t.setDaemon(true);return t; }
    private void onReady(Ready ready) {
        if (!running) return;
        try { scans.execute(() -> scan(ready)); }
        catch (RejectedExecutionException ignored) { /* shutting down */ }
    }
    void scanAll() {
        if (!running) return;
        try { registry.snapshots().forEach(this::scan); }
        catch (Exception e) { log.warn("[三方恢复扫描失败] type={}",e.getClass().getSimpleName()); }
    }
    private void scan(Ready ready) {
        if (!running) return;
        try {
            TenantUtils.execute(ready.tenantId(), () -> {
                long after = 0;
                while (running && registry.owns(ready)) {
                    var batch = devices.selectThirdPartyRecoveryBatch(ready.productId(),after,batchSize);
                    if (batch.isEmpty()) break;
                    for (var device : batch) {
                        if (!running || !registry.owns(ready)) return;
                        if (!Objects.equals(device.getDeviceType(),3)) continue;
                        try {
                            var state = monitoring.status(device.getId());
                            if ("monitoring".equals(state.get("status"))
                                    && "timeout".equals(state.get("communicationLevel"))
                                    && state.get("reportId") != null)
                                submit(ready,device.getId(),state.get("reportId"));
                        } catch (Exception e) {
                            log.warn("[三方恢复设备检查失败] tenant={} device={} type={}",ready.tenantId(),device.getId(),e.getClass().getSimpleName());
                        }
                    }
                    long next = batch.get(batch.size()-1).getId();
                    if (next <= after) break;
                    after = next;
                    if (batch.size() < batchSize) break;
                }
            });
        } catch (Exception e) {
            log.warn("[三方恢复连接扫描失败] tenant={} connection={} type={}",ready.tenantId(),ready.connectionId(),e.getClass().getSimpleName());
        }
    }
    private void submit(Ready ready,Long id,String report) {
        String key=ready.tenantId()+":"+id;
        if (!inFlight.add(key)) return;
        try {
            workers.execute(() -> {
                try {
                    if (!running || !registry.owns(ready)) return;
                    TenantUtils.execute(ready.tenantId(), () -> {
                        var result=monitoring.ensureMonitoring(id,report,
                                () -> running && registry.owns(ready));
                        if ("started".equals(result.get("recoveryAction")))
                            log.info("[三方定时恢复已确认] tenant={} device={}，等待本轮新体征",ready.tenantId(),id);
                    });
                } catch (Exception e) {
                    log.warn("[三方定时恢复未确认] tenant={} device={} type={}",ready.tenantId(),id,e.getClass().getSimpleName());
                } finally { inFlight.remove(key); }
            });
        } catch (RejectedExecutionException e) {
            inFlight.remove(key);
            log.warn("[三方恢复队列已满或关闭] device={}，本轮跳过",id);
        }
    }
    public synchronized void stop() {
        running=false;
        registry.listen(null);
        if(scans!=null) scans.shutdownNow();
        if(workers!=null) {
            workers.shutdown();
            try { if(!workers.awaitTermination(15,TimeUnit.SECONDS)) workers.shutdownNow(); }
            catch(InterruptedException e) { workers.shutdownNow();Thread.currentThread().interrupt(); }
        }
        inFlight.clear();
    }
}
