package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;
import cn.iocoder.yudao.module.iot.framework.jsy.config.JsyProperties;
import cn.iocoder.yudao.module.iot.service.thirdparty.jsy.JsyOpenApiClient.JsyApiException;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * [IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: JsyOpenApiClient（增量拉取）、JsyCallbackProcessor.processRecord（复用同一处理链：准入/归档/转换/幂等/入总线）、连接表/设备表
 * config: yudao.iot.jsy.compensation.*（enabled/interval-seconds/backfill-days/max-pages-per-round）
 * state: 游标外置 Redis iot:jsy:cursor:{deviceId}:{eventType}（重启不丢，IOT-12）；执行权 Redis 租约 iot:jsy:lease:compensation（IOT-13，独立租约键，不与中物云采集器互抢）
 * idempotency: 拉取记录经 processRecord 走 recordId 业务幂等（TTL 7d），与回调通道天然去重；游标推进在记录处理之后，崩溃最多重复拉取（幂等兜底）
 * failure: 单设备/单事件失败只中断该设备本轮（下轮重试），不影响其他设备；429/网络异常不盲重试（IOT-14）；游标不推进（原地重拉，幂等）
 * verification: 信封包装有单测（JsyCompensationSchedulerTest）；真实增量链路待 P2 联调（since 比对字段按入库时间理解，联调时与对方确认）
 *
 * 增量拉取补偿（设计稿 §6.6）：默认 5min，对每台已登记 jsy 设备 × {TRAINING, BP_HR} 调
 * records/incremental?since={游标}，拉到的记录包装为事件信封走与回调完全相同的处理链。
 */
@Component
@ConditionalOnProperty(prefix = "yudao.iot.jsy", name = "enabled", havingValue = "true")
public class JsyCompensationScheduler {

    private static final Logger log = LoggerFactory.getLogger(JsyCompensationScheduler.class);

    private static final List<String> EVENT_TYPES = List.of("TRAINING", "BP_HR");
    /** 供应商时间格式（GMT+8，Q8）。 */
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(java.time.ZoneId.of("GMT+8"));

    @Resource private JsyOpenApiClient client;
    @Resource private JsyCallbackProcessor processor;
    @Resource private IotThirdPartyConnectionMapper connections;
    @Resource private IotDeviceMapper devices;
    @Resource private IotProductMapper products;
    @Resource private StringRedisTemplate redis;
    @Resource private JsyProperties properties;

    private ScheduledExecutorService executor;

    @PostConstruct
    public void start() {
        if (!properties.getCompensation().isEnabled()) {
            log.info("[及时优补偿] 未启用（yudao.iot.jsy.compensation.enabled=false）");
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "iot-jsy-compensation");
            t.setDaemon(true);
            return t;
        });
        long interval = Math.max(60, properties.getCompensation().getIntervalSeconds());
        executor.scheduleWithFixedDelay(this::tickSafely, interval, interval, TimeUnit.SECONDS);
        log.info("[及时优补偿] 启动周期={}s backfillDays={}", interval, properties.getCompensation().getBackfillDays());
    }

    @PreDestroy
    public void stop() {
        if (executor != null) executor.shutdownNow();
    }

    void tickSafely() {
        try {
            tick();
        } catch (Exception failure) {
            log.warn("[及时优补偿异常] {}", failure.getMessage());
        }
    }

    void tick() {
        String leaseKey = "iot:jsy:lease:compensation";
        String owner = UUID.randomUUID().toString();
        long interval = Math.max(60, properties.getCompensation().getIntervalSeconds());
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(leaseKey, owner,
                Duration.ofSeconds(interval * 2)))) {
            return; // 其他实例持有租约（IOT-13）
        }
        try {
            // 后台线程无租户上下文：跨租户查连接/设备（与 IotRegisteredDeviceRealtime.reload 同模式），
            // 每条记录的处理链在 processRecord 内按 config.tenantId 恢复租户上下文。
            List<IotThirdPartyConnectionDO> configs = TenantUtils.executeIgnore(() -> connections.selectList(
                    new LambdaQueryWrapper<IotThirdPartyConnectionDO>()
                            .eq(IotThirdPartyConnectionDO::getAdapterType, "jsy")));
            for (IotThirdPartyConnectionDO config : configs) {
                if (config.getSubscriptionId() == null) continue; // 订阅未建（对账负责），无数据可拉
                // [IOT-DEPLOY] 2026-11-24 修正：按产品绑定解析设备（device.thirdPartyConnectionId
                // 首次数据前为 null，直接按它查会漏掉全部设备——与 JsySubscriptionSyncService.boundDevices 同因）。
                List<IotDeviceDO> localDevices = TenantUtils.executeIgnore(() -> boundDevices(config.getId()));
                for (IotDeviceDO device : localDevices) {
                    String sn = snOf(device);
                    if (sn == null) continue;
                    for (String eventType : EVENT_TYPES) {
                        pullDeviceEvents(config, device, eventType);
                    }
                }
            }
        } finally {
            if (owner.equals(redis.opsForValue().get(leaseKey))) redis.delete(leaseKey);
        }
    }

    private void pullDeviceEvents(IotThirdPartyConnectionDO config, IotDeviceDO device, String eventType) {
        String sn = snOf(device);
        if (sn == null) return;
        String cursorKey = "iot:jsy:cursor:" + device.getId() + ":" + eventType;
        // [IOT-DEPLOY] 2026-11-25 供应商时间约定修订：响应时间为毫秒 number → 游标统一存毫秒；
        // 兼容旧字符串日期游标；GET since 参数按约定格式化为 yyyy-MM-dd HH:mm:ss。
        String cursorRaw = redis.opsForValue().get(cursorKey);
        long cursorMs = timeToMillisText(cursorRaw);
        if (cursorMs <= 0) {
            // 首次回拉（Q9：近 backfillDays 天，默认 7）
            cursorMs = ZonedDateTime.now(java.time.ZoneId.of("GMT+8"))
                    .minusDays(properties.getCompensation().getBackfillDays())
                    .toInstant().toEpochMilli();
        }
        String since = formatTimeText(cursorMs);
        int limit = 100; // 供应商默认
        int pages = 0;
        try {
            while (pages < properties.getCompensation().getMaxPagesPerRound()) {
                pages++;
                JsonNode data = client.recordsIncremental(config, sn, eventType, since, limit);
                List<JsonNode> records = extractRecords(data);
                if (records.isEmpty()) return;
                long maxMs = cursorMs;
                for (JsonNode record : records) {
                    // 逐条走与回调相同的处理链（recordId 幂等防双通道重复；包装信封复用转换/归档/脱敏逻辑）
                    ObjectNode envelope = buildEnvelope(eventType, sn, record);
                    processor.processRecord(config.getTenantId(), config.getId(), eventType,
                            envelope.toString().getBytes(StandardCharsets.UTF_8));
                    long recordMs = recordTimeMs(record);
                    if (recordMs > maxMs) maxMs = recordMs;
                }
                redis.opsForValue().set(cursorKey, Long.toString(maxMs), Duration.ofDays(30));
                cursorMs = maxMs;
                since = formatTimeText(cursorMs);
                if (records.size() < limit) return; // 拉完
            }
            log.warn("[及时优补偿页数超限] connection={} device={} eventType={} pages={}（可能持续高吞吐，下轮继续）",
                    config.getId(), sn, eventType, pages);
        } catch (JsyApiException failure) {
            log.warn("[及时优补偿拉取失败] connection={} device={} eventType={} code={} msg={}（游标未推进，下轮重试）",
                    config.getId(), sn, eventType, failure.code, failure.getMessage());
        }
    }

    /** 响应 data 兼容 {list:[...]} 与直接数组两种形态（供应商文档未给出响应示例，联调时确认）。 */
    static List<JsonNode> extractRecords(JsonNode data) {
        if (data == null) return List.of();
        JsonNode list = data.path("list");
        if (list.isArray()) {
            List<JsonNode> result = new ArrayList<>();
            list.forEach(result::add);
            return result;
        }
        if (data.isArray()) {
            List<JsonNode> result = new ArrayList<>();
            data.forEach(result::add);
            return result;
        }
        return List.of();
    }

    /**
     * 增量记录（扁平结构，同 training/page 响应字段）包装为回调事件信封：
     * {eventId, eventType, deviceSn, recordId, uploadMethod, occurredTime, data:{扁平字段}}。
     * data 内 mobile/userName 会被处理链归档脱敏、且不进 properties（Q7）；数值字段由适配器白名单过滤。
     * [IOT-DEPLOY] 2026-11-25 供应商时间约定修订：记录内时间字段可能为毫秒 number，信封/适配器侧
     * 统一转为 yyyy-MM-dd HH:mm:ss 字符串（适配器 text() 只收字符串，number 会被丢弃）。
     */
    static ObjectNode buildEnvelope(String eventType, String deviceSn, JsonNode record) {
        com.fasterxml.jackson.databind.node.ObjectNode envelope =
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        String recordId = record.path("id").asText("");
        envelope.put("eventId", "inc-" + recordId);
        envelope.put("eventType", eventType);
        envelope.put("deviceSn", deviceSn);
        envelope.put("recordId", recordId);
        if (!record.path("uploadMethod").isMissingNode()) {
            envelope.set("uploadMethod", record.path("uploadMethod").deepCopy());
        }
        String occurred = formatTimeText(firstTimeMs(record, "startTime", "measureTime",
                "occurredTime", "createTime", "endTime"));
        if (occurred != null) envelope.put("occurredTime", occurred);
        ObjectNode data = envelope.putObject("data");
        record.fields().forEachRemaining(field -> {
            String key = field.getKey();
            if (key.equals("id") || key.equals("deviceSn")) return;
            if (TIME_FIELDS.contains(key)) {
                String text = formatTimeText(timeToMillis(field.getValue()));
                if (text != null) {
                    data.put(key, text);
                    return;
                }
            }
            data.set(key, field.getValue().deepCopy());
        });
        return envelope;
    }

    /** 供应商时间字段集合（number/字符串两形态兼容归一化）。 */
    private static final java.util.Set<String> TIME_FIELDS =
            java.util.Set.of("startTime", "endTime", "measureTime", "createTime", "occurredTime");

    /** [IOT-DEPLOY] 2026-11-25 时间归一化：number(毫秒) 或 string(yyyy-MM-dd HH:mm:ss) 统一转毫秒；非法返回 0。 */
    static long timeToMillis(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return 0;
        if (node.isNumber()) return saneMillis(node.asLong());
        return timeToMillisText(node.asText(""));
    }

    static long timeToMillisText(String text) {
        if (text == null) return 0;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return 0;
        if (trimmed.matches("\\d+")) return saneMillis(Long.parseLong(trimmed));
        try {
            return TIME.parse(trimmed, java.time.Instant::from).toEpochMilli();
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    /** 合理毫秒范围保护（早于 2001-09 的值视为非法，防把秒级时间戳/乱值当游标）。 */
    private static long saneMillis(long value) {
        return value > 1_000_000_000_000L ? value : 0;
    }

    /** 毫秒 → yyyy-MM-dd HH:mm:ss（GMT+8）；非法返回 null。 */
    static String formatTimeText(long millis) {
        if (millis <= 0) return null;
        return TIME.format(java.time.Instant.ofEpochMilli(millis));
    }

    /** 记录的可推进时间（毫秒），字段优先级与游标语义一致。 */
    private static long recordTimeMs(JsonNode record) {
        return firstTimeMs(record, "createTime", "occurredTime", "measureTime", "startTime", "endTime");
    }

    private static long firstTimeMs(JsonNode record, String... fields) {
        for (String field : fields) {
            long ms = timeToMillis(record.path(field));
            if (ms > 0) return ms;
        }
        return 0;
    }

    /** [IOT-DEPLOY] 2026-11-24 与 JsySubscriptionSyncService 同因修正：按产品绑定解析连接下设备。 */
    private List<IotDeviceDO> boundDevices(Long connectionId) {
        List<Long> productIds = TenantUtils.executeIgnore(() -> products.selectList(
                        new LambdaQueryWrapper<IotProductDO>()
                                .eq(IotProductDO::getThirdPartyConnectionId, connectionId)))
                .stream().map(IotProductDO::getId).toList();
        if (productIds.isEmpty()) return List.of();
        return TenantUtils.executeIgnore(() -> devices.selectList(new LambdaQueryWrapper<IotDeviceDO>()
                .in(IotDeviceDO::getProductId, productIds)
                .eq(IotDeviceDO::getDeviceType, 3)));
    }

    /** 设备 SN：externalDeviceId 优先，未回填时用 deviceName（三方登记约定 deviceName=SN）。 */
    private static String snOf(IotDeviceDO device) {
        if (device.getExternalDeviceId() != null && !device.getExternalDeviceId().isBlank()) {
            return device.getExternalDeviceId();
        }
        return device.getDeviceName() == null || device.getDeviceName().isBlank() ? null : device.getDeviceName();
    }
}
