package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.thirdparty.JsyIotAdapter;
import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyBpHrRecordDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyTrainingRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotJsyBpHrRecordMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotJsyTrainingRecordMapper;
import cn.iocoder.yudao.module.iot.dal.tdengine.IotThirdPartyRawMessageStore;
import cn.iocoder.yudao.module.iot.framework.jsy.config.JsyProperties;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotRegisteredDeviceRealtime;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyOfflineService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 及时优（JSY）回调处理链（设计稿 §6.3）：与中物云 MQTT 采集器平行、互不依赖。
 * [IOT-DEPLOY] 2026-11-26 用户定案：及时优数据**不入 TDengine**（事件型低频数据，非实时连续上报），
 * MySQL（iot_jsy_training_record / iot_jsy_bphr_record）为唯一业务存储；原「模板投影→消息总线→TD 属性入库」
 * 链路对 jsy 停用（物模型校验/规则引擎随停，告警二期改走 MySQL 查询）。
 * 依赖：IotRegisteredDeviceRealtime.publishJsy（名单准入+EMQX/Redis fanout，Q10 授权纯新增）；
 *      IotThirdPartyRawMessageStore（TD 原文归档留审计，tdengine 条件装配，nullable；测量数据不入 TD）。
 * 状态：有界内存队列不保证崩溃重放（P2 增量拉取补偿兜底）；eventId/recordId 幂等键外置 Redis（IOT-12）。
 * 幂等：eventId 防回调重推（Controller 同步段）；recordId 防双通道重复入库（本类 + MySQL uk_record 唯一键）；
 *      MySQL 插入失败回滚 recordId 幂等键，供对方重推/补偿重拉。
 * 隐私：原文归档前对 data.mobile/userName 脱敏；MySQL 记录表不含 mobile/userName（Q7 红线）。
 * 验证：设计稿 §11.1 模拟回调用例矩阵（TD 断言随 2026-11-26 定案改为 MySQL 断言）；中物云回归零影响（IOT-18）。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "yudao.iot.jsy", name = "enabled", havingValue = "true")
public class JsyCallbackProcessor {

    /** 回调事件（同步段验签幂等后投递；body 为原始字节，脱敏在 worker 归档前执行）。 */
    public record JsyEvent(long tenantId, long connectionId, String eventId, String eventType, byte[] body) {}

    @Resource private JsyProperties properties;
    @Resource private IotRegisteredDeviceRealtime registeredRealtime;
    @Resource private IotDeviceMapper devices;
    @Resource private IotThirdPartyOfflineService offline;
    @Resource private StringRedisTemplate redis;
    /** [IOT-DEPLOY] 2026-11-26 MySQL 唯一业务存储（用户定案，不入 TD）。 */
    @Resource private IotJsyTrainingRecordMapper trainingRecords;
    @Resource private IotJsyBpHrRecordMapper bpHrRecords;
    @Autowired(required = false) private IotThirdPartyRawMessageStore rawMessageStore;
    /** 订阅同步（P2 组件，同条件装配；弱依赖避免回填钩子硬耦合）。 */
    @Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<JsySubscriptionSyncService> jsyScopeSync;

    private final JsyIotAdapter adapter = new JsyIotAdapter();
    private BlockingQueue<JsyEvent> queue;
    private final List<Thread> workers = new ArrayList<>();
    private volatile boolean running;

    private final AtomicLong received = new AtomicLong();
    private final AtomicLong accepted = new AtomicLong();
    private final AtomicLong discarded = new AtomicLong();
    private final AtomicLong duplicated = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    @PostConstruct
    public void start() {
        queue = new ArrayBlockingQueue<>(Math.max(1, properties.getCallback().getQueueCapacity()));
        running = true;
        int count = Math.max(1, properties.getCallback().getWorkers());
        for (int i = 0; i < count; i++) {
            Thread t = new Thread(this::loop, "iot-jsy-callback-" + i);
            t.setDaemon(true);
            t.start();
            workers.add(t);
        }
        log.info("[及时优回调处理链] 启动 workers={} queueCapacity={}", count, properties.getCallback().getQueueCapacity());
    }

    @PreDestroy
    public void stop() {
        running = false;
        workers.forEach(Thread::interrupt);
    }

    /** 同步段投递；队列满返回 false（Controller 回滚幂等键后回 503，让对方重推）。 */
    public boolean enqueue(JsyEvent event) {
        return queue.offer(event);
    }

    /**
     * [IOT-DEPLOY] 补偿通道复用同一处理链（设计稿 §6.6）：
     * 增量拉取的扁平记录由 JsyCompensationScheduler 包装为事件信封后走 process()；
     * recordId 业务幂等防「回调 + 补偿」双通道重复（本方法不走 eventId 幂等，键在 Controller 同步段）。
     * modes: integrated, standalone；调用方为补偿调度器（Redis 租约单一执行权）。
     */
    public void processRecord(long tenantId, long connectionId, String eventType, byte[] envelopeBody) {
        TenantUtils.execute(tenantId, () -> process(new JsyEvent(
                tenantId, connectionId, "inc-" + UUID.randomUUID(), eventType, envelopeBody)));
    }

    public Map<String, Object> stats() {
        return Map.of("received", received.get(), "accepted", accepted.get(),
                "discarded", discarded.get(), "duplicated", duplicated.get(),
                "failed", failed.get(), "queueSize", queue == null ? 0 : queue.size());
    }

    private void loop() {
        while (running) {
            JsyEvent event;
            try {
                event = queue.take();
            } catch (InterruptedException closed) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                TenantUtils.execute(event.tenantId(), () -> process(event));
            } catch (Exception failure) {
                failed.incrementAndGet();
                log.warn("[及时优回调处理失败] tenant={} connection={} eventId={} error={}",
                        event.tenantId(), event.connectionId(), event.eventId(), failure.getClass().getSimpleName());
            }
        }
    }

    private void process(JsyEvent event) {
        received.incrementAndGet();
        JsonNode json = JsonUtils.parseTree(new String(event.body(), StandardCharsets.UTF_8));
        if (json == null || !json.isObject()) {
            failed.incrementAndGet();
            return;
        }
        String deviceSn = json.path("deviceSn").asText();
        // 1. 名单准入 + 实时 fanout（未登记设备丢弃并计数，沿用「未知设备不自动注册」决定）。
        var registered = registeredRealtime.publishJsy(event.tenantId(), event.connectionId(), deviceSn, event.body());
        if (registered == null) {
            discarded.incrementAndGet();
            log.debug("[及时优回调准入丢弃] tenant={} connection={} deviceSn={}", event.tenantId(), event.connectionId(), deviceSn);
            return;
        }
        // 2. TD 原文归档（归档前脱敏 mobile/userName，Q7）；失败仅告警不阻断（沿用中物云现状）。
        byte[] masked = maskPrivacy(event.body(), json);
        if (rawMessageStore != null) {
            try {
                rawMessageStore.insert(registered.tenant(), registered.connection(), registered.id(),
                        "jsy/callback/" + event.eventType(), masked);
            } catch (RuntimeException failure) {
                log.warn("[及时优原文入库失败] tenant={} connection={} device={} error={}",
                        registered.tenant(), registered.connection(), registered.id(), failure.getClass().getSimpleName());
            }
        }
        if (properties.isRawLogEnabled() && log.isInfoEnabled()) {
            log.info("[及时优回调脱敏载荷] tenant={} connection={} device={} eventType={} json={}",
                    event.tenantId(), event.connectionId(), deviceSn, event.eventType(),
                    new String(masked, StandardCharsets.UTF_8).replace("\r", "\\r").replace("\n", "\\n"));
        }
        // 3. 纯转换（core 层适配器）。
        Optional<ZhongwuyunIotAdapter.Observation> obs;
        try {
            obs = adapter.convert(event.eventType(), deviceSn, event.body());
        } catch (Exception invalid) {
            failed.incrementAndGet();
            log.warn("[及时优回调转换失败] deviceSn={} eventType={} error={}", deviceSn, event.eventType(), invalid.getMessage());
            return;
        }
        if (obs.isEmpty()) return;
        // 4. recordId 业务幂等（防回调+增量拉取双通道重复；recordId 缺失时退化用 eventId）。
        String recordId = json.path("recordId").asText("");
        String idemKey = "iot:jsy:record:" + event.eventType() + ":" + (recordId.isBlank() ? event.eventId() : recordId);
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(idemKey, "1",
                Duration.ofDays(properties.getCallback().getRecordTtlDays())))) {
            duplicated.incrementAndGet();
            return;
        }
        // 5. 设备一致性（沿用 Collector 冲突检查语义）+ 首次回填。
        IotDeviceDO device = devices.selectById(registered.id());
        if (device == null) return;
        if (device.getThirdPartyConnectionId() != null
                && !device.getThirdPartyConnectionId().equals(event.connectionId()))
            throw new IllegalStateException("设备来源冲突");
        if (device.getExternalDeviceId() != null && !device.getExternalDeviceId().equals(deviceSn))
            throw new IllegalStateException("供应商设备标识大小写冲突");
        if (device.getThirdPartyConnectionId() == null) {
            device.setThirdPartyConnectionId(event.connectionId());
            device.setExternalDeviceId(deviceSn);
            devices.updateById(device);
            // [IOT-DEPLOY] 首次回填连接归属后触发订阅 scope 同步（P2，设计稿 §6.4；异步不阻断入库）。
            if (jsyScopeSync != null) {
                var sync = jsyScopeSync.getIfAvailable();
                if (sync != null) sync.submitDeviceSaved(device, null, null);
            }
        }
        // 6. presence + 恢复 ONLINE（及时优不判离线：Collector 不持 jsy 租约，checkProduct 天然不扫描，Q6）。
        offline.record(device);
        // 7. [IOT-DEPLOY] 2026-11-26 用户定案：及时优数据**不入 TDengine**（事件型低频数据，非实时连续上报），
        //    MySQL 为唯一业务存储；原「模板投影→消息总线→TD 属性入库」链路对 jsy 停用（物模型校验/规则引擎随停，
        //    告警二期改走 MySQL 查询）。mobile/userName 不入 MySQL（Q7 红线）。
        //    幂等：MySQL uk_record 唯一键 + 既有 Redis recordId 幂等双保险；插入失败回滚幂等键供补偿重拉。
        try {
            persistMysqlRecord(event, json, registered.id(), deviceSn, obs.get());
            accepted.incrementAndGet();
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            duplicated.incrementAndGet();
        } catch (Exception failure) {
            failed.incrementAndGet();
            redis.delete(idemKey);
            log.warn("[及时优MySQL入库失败] tenant={} connection={} device={} eventId={} error={}（幂等键已回滚，待补偿重拉）",
                    event.tenantId(), event.connectionId(), registered.id(), event.eventId(),
                    failure.getClass().getSimpleName());
        }
    }

    /** [IOT-DEPLOY] 2026-11-26 MySQL 唯一业务存储：按事件类型落 iot_jsy_training_record / iot_jsy_bphr_record（列名与物模型标识符对应）。 */
    private void persistMysqlRecord(JsyEvent event, JsonNode json, long deviceId, String deviceSn,
                                    ZhongwuyunIotAdapter.Observation obs) {
        Map<String, Object> p = obs.properties();
        String occurredTime = json.path("occurredTime").asText("");
        LocalDateTime receiveTime = LocalDateTime.now();
        if ("TRAINING".equals(event.eventType())) {
            IotJsyTrainingRecordDO row = new IotJsyTrainingRecordDO();
            row.setConnectionId(event.connectionId());
            row.setDeviceId(deviceId);
            row.setDeviceSn(deviceSn);
            row.setEventId(event.eventId());
            row.setRecordId(str(p, "recordId"));
            row.setUploadMethod(intVal(p, "uploadMethod"));
            row.setPressure(num(p, "pressure"));
            row.setTrainDuration(num(p, "trainDuration"));
            row.setMode(str(p, "mode"));
            row.setProgram(str(p, "program"));
            row.setTrainState(str(p, "trainState"));
            row.setStartTime(str(p, "startTime"));
            row.setEndTime(str(p, "endTime"));
            row.setOccurredTime(occurredTime.isBlank() ? null : occurredTime);
            row.setSourceTimestamp(obs.sourceTimestamp() > 0 ? obs.sourceTimestamp() : null);
            row.setReceiveTime(receiveTime);
            trainingRecords.insert(row);
        } else {
            IotJsyBpHrRecordDO row = new IotJsyBpHrRecordDO();
            row.setConnectionId(event.connectionId());
            row.setDeviceId(deviceId);
            row.setDeviceSn(deviceSn);
            row.setEventId(event.eventId());
            row.setRecordId(str(p, "recordId"));
            row.setUploadMethod(intVal(p, "uploadMethod"));
            row.setSbpLeft(intVal(p, "sbpLeft"));
            row.setDbpLeft(intVal(p, "dbpLeft"));
            row.setSbpRight(intVal(p, "sbpRight"));
            row.setDbpRight(intVal(p, "dbpRight"));
            row.setHeartRate(intVal(p, "heartRate"));
            row.setMeasureTime(str(p, "measureTime"));
            row.setOccurredTime(occurredTime.isBlank() ? null : occurredTime);
            row.setSourceTimestamp(obs.sourceTimestamp() > 0 ? obs.sourceTimestamp() : null);
            row.setReceiveTime(receiveTime);
            bpHrRecords.insert(row);
        }
    }

    private static String str(Map<String, Object> properties, String key) {
        Object value = properties.get(key);
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static Double num(Map<String, Object> properties, String key) {
        Object value = properties.get(key);
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static Integer intVal(Map<String, Object> properties, String key) {
        Object value = properties.get(key);
        return value instanceof Number number ? (int) number.doubleValue() : null;
    }

    /** 归档前脱敏：data.mobile/userName → "***"（Q7 定案，明文手机号不落地）；无隐私字段时原样返回。 */
    private static byte[] maskPrivacy(byte[] body, JsonNode json) {
        JsonNode data = json.path("data");
        if (!data.isObject() || (!data.has("mobile") && !data.has("userName"))) return body;
        ObjectNode copy = json.deepCopy();
        ObjectNode dataCopy = (ObjectNode) copy.path("data");
        if (dataCopy.has("mobile")) dataCopy.put("mobile", "***");
        if (dataCopy.has("userName")) dataCopy.put("userName", "***");
        return JsonUtils.toJsonString(copy).getBytes(StandardCharsets.UTF_8);
    }
}