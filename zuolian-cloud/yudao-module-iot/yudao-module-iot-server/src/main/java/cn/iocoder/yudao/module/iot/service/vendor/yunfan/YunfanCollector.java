package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.core.thirdparty.yunfan.YunfanRuidaIotAdapter;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanCommandLogDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 云帆 FDV6-W MQTT 采集器（方案②：deviceType=0 直连 + protocolType=yunfan，05 §3.1/§3.4）。
 *
 * <p>镜像 {@code IotThirdPartyCollector}（SmartLifecycle + Redis 租约 + 有界队列 + SHA-256 去重），
 * 但云帆为单共享 EMQX 连接 + 通配订阅 /Radar60FL/+/sys/property/post（非每设备连接、无连接记录）。
 * 单一执行权租约 iot:yunfan:collector:lease（IOT-13）：仅 owner 实例订阅/处理/离线检查，非 owner 待机；
 * 拆出 IoT 独立部署时旧集成实例须停本采集器（同源开关 yudao.iot.yunfan.enabled，禁新旧双跑）.
 *
 * <p>上行处理链：MQTT 回调仅入队（拒绝 retained/超大/租约过期）→ tick drain → Registry 识别 IMEI（产品 yunfan 校验）
 * → adapter.convert → 去重 → online.record（presence + 状态）→ identifiers() 投影 → 实时双发（A 方案共享 topic）
 * + thing.property.post（历史/规则链路）；告警类跳变（跌倒/呼救 0→1、心跳 1→0）额外发 alarm 帧
 * （带 alertType，冷却节流，guard 消费分型落库 guard_fall_alert.alert_type）.
 *
 * <p>离线检查：owner 每 offlineCheckSeconds 遍历云帆产品调 online.checkProduct（15min 无上行置 OFFLINE，IOT-13）；
 * 命令下行：owner 每 tick drainQueue（回调 publishDownlink 发布）+ 每 commandScanSeconds scanTimeouts；
 * opt 响应经 receive 路由 commandService.markResponse 关联终态（阶段4，CommandService 不反向依赖本类）.
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: YunfanProperties（配置）、StringRedisTemplate（租约/去重）、YunfanDeviceRegistry（识别）、
 *               YunfanRuidaIotAdapter（core 纯 Java 转换）、YunfanOnlineService（presence/离线）、
 *               YunfanRealtimePublisher（A 方案双发）、IotDeviceMessageProducer（跨进程总线 IOT-11）、
 *               YunfanCommandService（下行编排，经 DownlinkPublisher 回调发布，不反向依赖）、
 *               YunfanEventLogService（告警类跳变旁路落库 yunfan-eventlog-v1，内部吞异常）、
 *               IotProductMapper / IotDeviceMapper（产品/设备）；跨模块仅 API 契约（IOT-02）
 * config: yudao.iot.yunfan.*（凭据外置 IOT-08）；yudao.iot.yunfan.dedup-seconds / alarm-cooldown-seconds
 * state: 租约/去重/告警前值/告警冷却外置 Redis（IOT-12）；队列/在线去重为进程内存（重启重建，明确边界）
 * idempotency: SHA-256(imei+原始报文) 去重抑制 QoS1 重投递；property.post 消费侧幂等
 * failure: 连接/订阅失败冷却重试不阻断；单报文异常仅计数不断会话；租约过期即停处理（IOT-14 不盲重试）
 * verification: YunfanCollectorTest（租约/识别/投影/去重/离线）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Component
public class YunfanCollector implements SmartLifecycle {

    /** 消息总线 serverId 标识（云帆自有，与维森/中物云隔离）. */
    static final String SERVER_ID = "yunfan";
    /** 单一执行权租约 key（单共享连接，全局唯一 owner，IOT-13）. */
    static final String LEASE_KEY = "iot:yunfan:collector:lease";
    private static final String DEDUP_PREFIX = "iot:yunfan:seen:";
    private static final int MAX_BODY = 65536;

    @Resource
    private YunfanProperties properties;
    @Resource
    private StringRedisTemplate redis;
    @Resource
    private YunfanDeviceRegistry registry;
    @Resource
    private YunfanOnlineService online;
    @Resource
    private YunfanRealtimePublisher realtime;
    @Resource
    private IotDeviceMessageProducer producer;
    @Resource
    private IotProductMapper products;
    @Resource
    private IotDeviceMapper devices;
    @Resource
    private YunfanCommandService commandService;
    @Resource
    private YunfanEventLogService eventLog;

    /** QoS1 重投递去重窗口（秒）：相同原始报文短窗内去重；合法重复读数间隔通常更大不受影响. */
    @Value("${yudao.iot.yunfan.dedup-seconds:5}")
    private int dedupSeconds = 5;
    /** 同设备同类告警冷却（秒，防刷屏；SETNX TTL 外置 Redis，04 §3 口径，guard 阶段6 落库同口径）. */
    @Value("${yudao.iot.yunfan.alarm-cooldown-seconds:60}")
    private int alarmCooldownSeconds = 60;

    /** 告警跳变前值 Redis key 前缀（值=最近一次该属性值，无 TTL；IOT-12 重启不丢不重）. */
    static final String ALARM_STATE_PREFIX = "iot:yunfan:alarm-state:";
    /** 告警冷却 Redis key 前缀（SETNX TTL=alarmCooldownSeconds，按设备+动作类型隔离）. */
    static final String ALARM_COOLDOWN_PREFIX = "iot:yunfan:alarm-cooldown:";

    /**
     * 告警源定义（04 §3 泛化三类，2026-11-24 按厂商文档 V1.3 定版）：属性 → 动作类型 + 触发值。
     * 跌倒 fallStatus 0→1（协议「状态变化上报」）、呼救 askForHelp 0→1（协议「1=告警」）、
     * 心跳 heartBeat 1→0（协议「0=异常、状态变化主动上报」）；持续触发态不重复，回落后再触发再告警。
     */
    private static final Map<String, AlertSource> ALARM_SOURCES = buildAlarmSources();

    private record AlertSource(String alertType, int triggerValue) {
    }

    private static Map<String, AlertSource> buildAlarmSources() {
        Map<String, AlertSource> sources = new LinkedHashMap<>();
        sources.put("fallStatus", new AlertSource("FALL", 1));
        sources.put("askForHelp", new AlertSource("HELP", 1));
        sources.put("heartBeat", new AlertSource("HEARTBEAT", 0));
        return Map.copyOf(sources);
    }

    private final YunfanRuidaIotAdapter adapter = new YunfanRuidaIotAdapter();
    private final String owner = UUID.randomUUID().toString();
    private final AtomicLong totalPackets = new AtomicLong();
    private final AtomicLong droppedUnknown = new AtomicLong();
    private final AtomicLong rejectedQueue = new AtomicLong();
    private final AtomicLong dedupSkipped = new AtomicLong();
    /** productId → 下次离线检查毫秒（节流，owner 每 offlineCheckSeconds 一次）. */
    private final Map<Long, Long> offlineChecks = new ConcurrentHashMap<>();
    /**
     * 模板投影字段集 = 模板上报字段集（reportIdentifiers()，监测 9 字段，2026-11-23 定版）：
     * TD 写入以数据库物模型为准过滤，投影集与物模型同步服务同源，保证 PROPERTY_POST 字段 = TD 超级表列；
     * 配置/信息字段经 get 命令应答展示（命令日志+维护页快照），不入时序库（IOT-18）。
     */
    private final Set<String> identifiers = IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.reportIdentifiers();

    private volatile boolean running;
    private ScheduledExecutorService executor;
    private volatile MqttClient client;
    private volatile BlockingQueue<Packet> queue;
    private volatile long leaseUntil;
    private volatile long retryAfter;
    /** 下次命令超时扫描毫秒（节流 commandScanSeconds，owner）. */
    private volatile long nextCommandScan;

    private static final DefaultRedisScript<Long> RENEW = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('expire',KEYS[1],ARGV[2]) else return 0 end",
            Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",
            Long.class);

    private record Packet(String topic, byte[] body) {
    }

    // ========== 观测计数（IOT-16） ==========

    public long getTotalPackets() {
        return totalPackets.get();
    }

    public long getDroppedUnknown() {
        return droppedUnknown.get();
    }

    public long getRejectedQueue() {
        return rejectedQueue.get();
    }

    public long getDedupSkipped() {
        return dedupSkipped.get();
    }

    // ========== SmartLifecycle（同源开关，IOT-13 禁双跑） ==========

    @Override
    public boolean isAutoStartup() {
        return properties.isEnabled();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.isEnabled()) {
            return;
        }
        running = true;
        queue = new ArrayBlockingQueue<>(properties.getCollector().getQueueCapacity());
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "iot-yunfan-collector");
            t.setDaemon(true);
            return t;
        });
        int tick = properties.getCollector().getTickSeconds();
        log.info("[云帆MQTT采集启动] 通配订阅={} 租约={}s tick={}s（单一执行权，IOT-13）",
                properties.getMqtt().getSubscribeTopic(), properties.getCollector().getLeaseSeconds(), tick);
        executor.scheduleWithFixedDelay(this::tick, 0, tick, TimeUnit.SECONDS);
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
        disconnect();
        releaseLease();
    }

    // ========== 协调 tick（租约 + 连接 + drain + 离线检查） ==========

    private void tick() {
        if (!running) {
            return;
        }
        try {
            TenantUtils.executeIgnore(this::reconcile);
        } catch (Exception e) {
            log.warn("[云帆采集协调失败] {}", e.getClass().getSimpleName());
        }
    }

    private void reconcile() {
        if (!acquireOrRenewLease()) {
            disconnect();
            return;
        }
        leaseUntil = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(properties.getCollector().getLeaseLocalSeconds());
        String brokerUri = properties.getMqtt().getBrokerUri();
        if (brokerUri == null || brokerUri.isBlank()) {
            log.warn("[云帆MQTT未配置broker] 跳过连接（yudao.iot.yunfan.mqtt.broker-uri）");
            return;
        }
        if (client == null || !client.isConnected()) {
            if (System.currentTimeMillis() < retryAfter) {
                return;
            }
            try {
                connect();
            } catch (Exception e) {
                disconnect();
                retryAfter = System.currentTimeMillis() + properties.getMqtt().getRetrySeconds() * 1000L;
                log.warn("[云帆MQTT订阅失败] {}s 后重试 type={}",
                        properties.getMqtt().getRetrySeconds(), e.getClass().getSimpleName());
                return;
            }
        }
        // drain 上行队列（有界，单 tick 最多 drainBatch 条）
        BlockingQueue<Packet> q = queue;
        if (q != null) {
            for (int i = 0; i < properties.getCollector().getDrainBatch(); i++) {
                Packet packet = q.poll();
                if (packet == null) {
                    break;
                }
                try {
                    receive(packet);
                } catch (Exception e) {
                    log.warn("[云帆上行处理失败] topic={} type={}", packet.topic(), e.getClass().getSimpleName());
                }
            }
        }
        checkOffline();
        // 阶段4：命令下行 drain（每 tick，owner 发布）+ 超时扫描（节流 commandScanSeconds）
        commandService.drainQueue(this::publishDownlink);
        long nowMs = System.currentTimeMillis();
        if (nowMs >= nextCommandScan) {
            commandService.scanTimeouts();
            nextCommandScan = nowMs + properties.getCollector().getCommandScanSeconds() * 1000L;
        }
    }

    /** owner 每 offlineCheckSeconds 遍历云帆产品，在各自租户上下文内调 online.checkProduct（IOT-13）. */
    private void checkOffline() {
        long now = System.currentTimeMillis();
        long interval = properties.getCollector().getOfflineCheckSeconds() * 1000L;
        for (IotProductDO p : products.selectListByProtocolType(YunfanThingModelSyncService.PROTOCOL_TYPE)) {
            if (now < offlineChecks.getOrDefault(p.getId(), 0L)) {
                continue;
            }
            TenantUtils.execute(p.getTenantId(), () -> online.checkProduct(p.getId(), this::ownsLease));
            offlineChecks.put(p.getId(), now + interval);
        }
    }

    private boolean ownsLease() {
        return owner.equals(redis.opsForValue().get(LEASE_KEY));
    }

    private boolean acquireOrRenewLease() {
        int leaseSeconds = properties.getCollector().getLeaseSeconds();
        Boolean acquired = redis.opsForValue().setIfAbsent(LEASE_KEY, owner, Duration.ofSeconds(leaseSeconds));
        if (Boolean.TRUE.equals(acquired)) {
            return true;
        }
        Long renewed = redis.execute(RENEW, java.util.List.of(LEASE_KEY), owner, String.valueOf(leaseSeconds));
        return Long.valueOf(1).equals(renewed);
    }

    private void releaseLease() {
        try {
            redis.execute(RELEASE, java.util.List.of(LEASE_KEY), owner);
        } catch (Exception ignored) {
            // 释放失败由 TTL 兜底（leaseSeconds 后自动过期）
        }
    }

    // ========== MQTT 连接 / 回调（仅入队，非阻塞） ==========

    private void connect() throws Exception {
        disconnect();
        YunfanProperties.Mqtt mqtt = properties.getMqtt();
        client = createClient(mqtt.getBrokerUri(), mqtt.getClientIdPrefix() + owner.substring(0, 8));
        client.setTimeToWait(10000);
        client.setCallback(new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
                log.warn("[云帆MQTT连接中断] 等待 tick 重连 type={}",
                        cause == null ? "null" : cause.getClass().getSimpleName());
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                if (message.isRetained() || message.getPayload().length > MAX_BODY
                        || System.nanoTime() > leaseUntil) {
                    return;
                }
                BlockingQueue<Packet> q = queue;
                if (q == null || !q.offer(new Packet(topic, message.getPayload().clone()))) {
                    rejectedQueue.incrementAndGet();
                }
            }
        });
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(false);
        options.setConnectionTimeout(mqtt.getConnectionTimeoutSeconds());
        options.setKeepAliveInterval(mqtt.getKeepAliveIntervalSeconds());
        if (mqtt.getUsername() != null && !mqtt.getUsername().isBlank()) {
            options.setUserName(mqtt.getUsername());
        }
        if (mqtt.getPassword() != null && !mqtt.getPassword().isBlank()) {
            options.setPassword(mqtt.getPassword().toCharArray());
        }
        client.connect(options);
        var ack = client.subscribeWithResponse(mqtt.getSubscribeTopic(), mqtt.getQos());
        int[] granted = ack.getGrantedQos();
        if (granted == null || granted.length != 1 || granted[0] < 0 || granted[0] > 2) {
            throw new IllegalStateException("供应商未确认订阅成功");
        }
        log.info("[云帆MQTT订阅成功] topic={} qos={}", mqtt.getSubscribeTopic(), granted[0]);
    }

    /** 测试注入假 MqttClient（镜像 IotThirdPartyCollector.createClient）. */
    MqttClient createClient(String uri, String clientId) throws Exception {
        return new MqttClient(uri, clientId, new MemoryPersistence());
    }

    private void disconnect() {
        MqttClient c = client;
        client = null;
        if (c == null) {
            return;
        }
        try {
            if (c.isConnected()) {
                c.disconnectForcibly(0, 1000);
            }
            c.close();
        } catch (Exception ignored) {
            // 关闭失败不阻断（租约 TTL 兜底）
        }
    }

    /**
     * 阶段4：owner 发布下行报文到设备 set/get topic（复用本采集器共享 MQTT 连接，IOT-13 仅 owner 发布）.
     *
     * <p>由 {@link YunfanCommandService#drainQueue} 经回调调用；连接不可用返回 false（命令置 FAIL）。
     * topic 模板可配置（mqtt.set-topic-template / get-topic-template，【待协议核对 IOT-17】）.
     */
    boolean publishDownlink(String imei, String commandType, String payloadJson) {
        MqttClient c = client;
        if (c == null || !c.isConnected() || payloadJson == null) {
            return false;
        }
        String template = IotYunfanCommandLogDO.TYPE_SET.equals(commandType)
                ? properties.getMqtt().getSetTopicTemplate()
                : properties.getMqtt().getGetTopicTemplate();
        String topic = String.format(template, imei);
        try {
            MqttMessage msg = new MqttMessage(payloadJson.getBytes(StandardCharsets.UTF_8));
            msg.setQos(properties.getMqtt().getQos());
            c.publish(topic, msg);
            log.info("[云帆下行发布] imei={} type={} topic={}", imei, commandType, topic);
            return true;
        } catch (Exception e) {
            log.warn("[云帆下行发布失败] imei={} type={} topic={} err={}",
                    imei, commandType, topic, e.getClass().getSimpleName());
            return false;
        }
    }

    // ========== 上行处理（识别 → 转换 → 去重 → presence → 投影 → 双发） ==========

    void receive(Packet packet) throws Exception {
        totalPackets.incrementAndGet();
        String imei = parseImei(packet.topic());
        if (imei == null) {
            droppedUnknown.incrementAndGet();
            return;
        }
        Optional<YunfanDeviceRegistry.DeviceIdentity> resolved = registry.resolve(imei);
        if (resolved.isEmpty()) {
            droppedUnknown.incrementAndGet();
            return;
        }
        YunfanDeviceRegistry.DeviceIdentity identity = resolved.get();
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(packet.topic(), imei, packet.body());
        if (obs.isEmpty()) {
            // 阶段4：get/set 响应（opt）路由到命令服务关联终态；非 post 非 opt 报文忽略
            adapter.parseResponse(packet.body()).ifPresent(resp ->
                    commandService.markResponse(imei, resp.opt(), resp.res(), resp.paramsJson()));
            return;
        }
        // QoS1 重投递去重（相同原始报文短窗内抑制；presence 仍由后续合法报文刷新）
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest((imei + ":" + new String(packet.body(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8)));
        String dedupKey = DEDUP_PREFIX + hash;
        if (Boolean.TRUE.equals(redis.hasKey(dedupKey))) {
            dedupSkipped.incrementAndGet();
            return;
        }
        TenantUtils.execute(identity.tenantId(), () -> {
            try {
                IotDeviceDO device = devices.selectById(identity.deviceId());
                if (device == null) {
                    return;
                }
                online.record(device);
                Map<String, Object> projected = project(obs.get().properties());
                if (projected.isEmpty()) {
                    return;
                }
                redis.opsForValue().set(dedupKey, "1", Duration.ofSeconds(dedupSeconds));
                Map<String, Object> signs = new LinkedHashMap<>(projected);
                signs.put("receivedTime", obs.get().receivedTime());
                realtime.publish(identity, "signs", signs);
                producer.sendDeviceMessage(IotDeviceMessage.requestOf(identity.deviceId(), identity.tenantId(),
                        SERVER_ID, IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod(), projected));
                publishAlarmIfJumped(identity, projected, obs.get().receivedTime());
                // yunfan-eventlog-v1：告警类跳变旁路落库（内部吞异常，不影响本主链路）
                eventLog.recordIfJumped(identity, projected, obs.get().receivedTime());
            } catch (Exception e) {
                log.warn("[云帆上行入库失败] device={} type={}", identity.deviceId(), e.getClass().getSimpleName());
            }
        });
    }

    /** 云帆自有投影：仅上报模板 identifiers 内字段（不复用中物云 project，IOT-18）. */
    private Map<String, Object> project(Map<String, Object> properties) {
        Map<String, Object> values = new LinkedHashMap<>();
        properties.forEach((k, v) -> {
            if (identifiers.contains(k)) {
                values.put(k, v);
            }
        });
        return values;
    }

    /**
     * 告警类属性跳变检测并发布实时告警事件（04 §3 三源泛化，仅租约 owner 执行，IOT-13）。
     *
     * <p>跳变语义（厂商协议 V1.3「状态变化主动上报」）：属性值相对上次变化且等于触发值才告警——
     * 跌倒/呼救 0→1、心跳 1→0；持续触发态不重复，回落后再次触发会再告警（前值外置 Redis，IOT-12）。
     * 冷却 SETNX TTL（alarmCooldownSeconds，按设备+动作类型隔离）防短窗重复；告警帧带 alertType
     * 供 guard 消费端分型落库（guard_fall_alert.alert_type）。
     */
    private void publishAlarmIfJumped(YunfanDeviceRegistry.DeviceIdentity identity,
                                      Map<String, Object> projected, long receivedTime) {
        ALARM_SOURCES.forEach((key, source) -> {
            Object value = projected.get(key);
            if (!(value instanceof Integer current)) {
                return; // 本帧未含该属性（事件驱动，状态不变不报）
            }
            String stateKey = ALARM_STATE_PREFIX + identity.deviceId() + ":" + source.alertType();
            String prev = redis.opsForValue().get(stateKey);
            boolean changed = prev == null || !prev.equals(String.valueOf(current));
            if (changed && current == source.triggerValue()) {
                String cooldownKey = ALARM_COOLDOWN_PREFIX + identity.deviceId() + ":" + source.alertType();
                Boolean first = redis.opsForValue().setIfAbsent(cooldownKey, "1",
                        Duration.ofSeconds(alarmCooldownSeconds));
                if (Boolean.TRUE.equals(first)) {
                    Map<String, Object> alarm = new TreeMap<>(projected);
                    alarm.put("alertType", source.alertType());
                    alarm.put("receivedTime", receivedTime);
                    realtime.publish(identity, "alarm", alarm);
                    log.info("[云帆告警] device={} imei={} type={} key={} prev={}（冷却 {}s，guard 落库）",
                            identity.deviceId(), identity.imei(), source.alertType(), key,
                            prev == null ? "null" : prev, alarmCooldownSeconds);
                }
            }
            if (changed) {
                redis.opsForValue().set(stateKey, String.valueOf(current));
            }
        });
    }

    /** 从 topic /Radar60FL/{IMEI}/sys/property/post 解析 IMEI（防御非法 topic）. */
    private static String parseImei(String topic) {
        if (topic == null) {
            return null;
        }
        String[] parts = topic.split("/");
        // ["", "Radar60FL", "{IMEI}", "sys", "property", "post"]
        if (parts.length < 3 || !"Radar60FL".equals(parts[1])) {
            return null;
        }
        String imei = parts[2];
        return imei.matches("[A-Za-z0-9_.:-]{1,128}") ? imei : null;
    }
}