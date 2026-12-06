package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDeviceSaveReqVO;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;
import cn.iocoder.yudao.module.iot.dal.tdengine.IotThirdPartyRawMessageStore;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.context.SmartLifecycle;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 共享Redis租约保护后台订阅；配置/模板归IoT，不调用其他server实现。
 * 仅授权的监测中超时任务在启动后尝试恢复；不自动停止；内存队列不保证崩溃重放；重连/模板回归测试见thirdparty测试目录。
 */
@Slf4j
@Component
public class IotThirdPartyCollector implements SmartLifecycle {
    @Resource private IotThirdPartyConnectionMapper connections;
    @Resource private IotProductMapper products;
    @Resource private IotDeviceMapper devices;
    @Resource private IotDeviceService deviceService;
    @Resource private IotThirdPartySecretCodec secrets;
    @Resource private IotDeviceMessageProducer producer;
    @Resource private StringRedisTemplate redis;
    @Resource private List<IotThirdPartyAdapter> adapters;
    @Resource private IotThirdPartyMonitoringService monitoring;
    @Resource private IotThirdPartyOfflineService offline;
    @Resource private IotThirdPartyRecoveryRegistry recoveryRegistry;
    @Resource private IotThirdPartyProductSupport productSupport;
    @Autowired(required = false) private IotThirdPartyRawMessageStore rawMessageStore;
    /** 仅调试时开启，默认不输出原始体征数据。 */
    @Value("${yudao.iot.third-party.raw-log-enabled:false}")
    private boolean rawLogEnabled;
    private final String owner = UUID.randomUUID().toString();
    private final Map<Long, Long> offlineChecks = new ConcurrentHashMap<>();
    private final Map<Long, Session> sessions = new ConcurrentHashMap<>();
    private final Map<Long, Map<String, Object>> states = new ConcurrentHashMap<>();
    private volatile boolean running;
    private ScheduledExecutorService executor;
    private static final DefaultRedisScript<Long> RENEW =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1])==ARGV[1] then return"
                            + " redis.call('expire',KEYS[1],30) else return 0 end",
                    Long.class);
    private static final DefaultRedisScript<Long> RELEASE =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1])"
                            + " else return 0 end",
                    Long.class);

    private static class Session {
        IotThirdPartyConnectionDO config;
        IotProductDO product;
        IotThirdPartyAdapter adapter;
        IotThirdPartyModelTemplateEnum model;
        MqttClient client;
        String fingerprint;
        long leaseUntil;
        long retryAfter;
        String generation;
        final BlockingQueue<Packet> queue = new ArrayBlockingQueue<>(500);
    }

    private record Packet(String topic, byte[] body) {}

    public Map<String, Object> state(Long id) {
        return states.getOrDefault(id, Map.of("connectionState", "待发布或未启用"));
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() { return true; }

    public void start() {
        if (running) return;
        running = true;
        executor =
                Executors.newSingleThreadScheduledExecutor(
                        r -> {
                            Thread t = new Thread(r, "iot-third-party");
                            t.setDaemon(true);
                            return t;
                        });
        log.info("[三方MQTT启动恢复] 自动读取已启用连接及已发布三方产品，恢复订阅；就绪后由独立恢复调度器定期检查，不自动停止");
        executor.scheduleWithFixedDelay(this::tick, 0, 3, TimeUnit.SECONDS);
    }

    public void stop() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(8, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        sessions.values().forEach(this::close);
        sessions.clear();
    }

    private String lease(Long id) {
        return "iot:third-party:lease:" + id;
    }

    private void tick() {
        if (!running) return;
        try {
            TenantUtils.executeIgnore(this::reconcile);
        } catch (Exception e) {
            log.warn("三方采集协调失败: {}", e.getClass().getSimpleName());
        }
    }

    private void reconcile() {
        var configs = connections.selectList();
        Set<Long> active = new HashSet<>();
        for (var c : configs) {
            // [IOT-DEPLOY] 2026-11-14 跳过无 MQTT 适配器的连接（如及时优 jsy 走 HTTP 回调自有通道）。
            // 纯新增守卫：不跳过则下方 orElseThrow() 会中断整个 reconcile，波及中物云采集（IOT-18 红线，Q10 授权）。
            if (adapters.stream().noneMatch(a -> a.type().equals(c.getAdapterType()))) continue;
            TenantUtils.execute(
                    c.getTenantId(),
                    () -> {
                        var p =
                                products.selectOne(
                                        IotProductDO::getThirdPartyConnectionId, c.getId());
                        boolean held =
                                Boolean.TRUE.equals(
                                                redis.opsForValue()
                                                        .setIfAbsent(
                                                                lease(c.getId()),
                                                                owner,
                                                                Duration.ofSeconds(30)))
                                        || Long.valueOf(1)
                                                .equals(
                                                        redis.execute(
                                                                RENEW,
                                                                List.of(lease(c.getId())),
                                                                owner));
                        if (!held) {
                            disconnect(sessions.get(c.getId()));
                            setState(c.getId(), "其他实例采集中", null);
                            return;
                        }
                        if (p != null && Objects.equals(p.getDeviceType(), 3)
                                && System.currentTimeMillis() >= offlineChecks.getOrDefault(c.getId(), 0L)) {
                            offline.checkProduct(p.getId(),
                                    () -> owner.equals(redis.opsForValue().get(lease(c.getId()))));
                            offlineChecks.put(c.getId(), System.currentTimeMillis() + 30000);
                        }
                        if (c.getStatus() != 0
                                || p == null
                                || p.getStatus() != 1
                                || p.getDeviceType() != 3) {
                            recoveryRegistry.invalidate(c.getId());
                            setState(c.getId(), "待发布或已停用", null);
                            return;
                        }
                        IotThirdPartyModelTemplateEnum model;
                        try { model = productSupport.modelFor(p); }
                        catch (RuntimeException e) { recoveryRegistry.invalidate(c.getId()); setState(c.getId(), "物模型模板未选择", e.getMessage()); return; }
                        active.add(c.getId());
                        String fp = JsonUtils.toJsonString(c) + ":" + p.getId() + ":" + p.getCategoryId() + ":" + model.version();
                        Session s = sessions.get(c.getId());
                        if (s != null && !fp.equals(s.fingerprint)) {
                            close(s);
                            sessions.remove(c.getId());
                            s = null;
                        }
                        if (s == null) {
                            s = new Session();
                            s.config = c;
                            s.product = p;
                            s.model = model;
                            s.fingerprint = fp;
                            s.adapter =
                                    adapters.stream()
                                            .filter(a -> a.type().equals(c.getAdapterType()))
                                            .findFirst()
                                            .orElseThrow();
                            sessions.put(c.getId(), s);
                        }
                        s.leaseUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
                        if (s.client == null || !s.client.isConnected()) {
                            if (System.currentTimeMillis() < s.retryAfter) return;
                            try {
                                connect(s);
                            } catch (Exception e) {
                                disconnect(s);
                                s.retryAfter = System.currentTimeMillis() + 15000;
                                setState(c.getId(), "连接失败", e.getClass().getSimpleName());
                                log.warn("[三方MQTT订阅失败] connection={} type={}，15秒后重试", c.getId(), e.getClass().getSimpleName());
                                return;
                            }
                        }
                        setState(c.getId(), "已连接", null);
                        for (int i = 0; i < 50; i++) {
                            Packet packet = s.queue.poll();
                            if (packet == null) break;
                            try {
                                receive(s, packet);
                            } catch (Exception e) {
                                setState(c.getId(), "已连接，存在处理失败", e.getClass().getSimpleName());
                                log.warn(
                                        "三方消息处理失败 connection={} type={}",
                                        c.getId(),
                                        e.getClass().getSimpleName());
                            }
                        }
                        publishRecoveryReady(s);
                    });
        }
        for (Long id : new ArrayList<>(sessions.keySet()))
            if (!active.contains(id)) {
                close(sessions.remove(id));
            }
    }

    /** [IOT-DEPLOY] Publish readiness only; recovery HTTP runs in its own bounded worker pool. */
    private void publishRecoveryReady(Session s) {
        if (s.generation == null || !s.queue.isEmpty() || s.client == null || !s.client.isConnected()) {
            recoveryRegistry.invalidate(s.config.getId());
            return;
        }
        recoveryRegistry.publish(new IotThirdPartyRecoveryRegistry.Ready(s.config.getTenantId(),
                s.config.getId(),s.product.getId(),s.generation,owner,s.leaseUntil));
    }

    private void setState(Long id, String state, String error) {
        states.compute(
                id,
                (k, old) -> {
                    if (old == null || !Objects.equals(old.get("connectionState"), state))
                        log.info("[三方MQTT连接状态] connection={} state={}", id, state);
                    var n = new HashMap<String, Object>();
                    if (old != null) n.putAll(old);
                    n.put("connectionState", state);
                    n.put("error", error == null ? "" : error);
                    return n;
                });
    }

    private void connect(Session s) throws Exception {
        disconnect(s);
        s.client = createClient(s.config.getBrokerUri(), "iot3-" + s.config.getId() + "-" + owner.substring(0, 8));
        // Paho 同步订阅默认可能无限等待；连接/订阅失败交由协调任务重试。
        s.client.setTimeToWait(10000);
        s.client.setCallback(
                new MqttCallback() {
                    public void connectionLost(Throwable cause) {
                        recoveryRegistry.invalidate(s.config.getId());
                        setState(s.config.getId(), "连接中断，等待重连", null);
                    }

                    public void deliveryComplete(IMqttDeliveryToken token) {}

                    public void messageArrived(String topic, MqttMessage m) {
                        if (m.isRetained()
                                || m.getPayload().length > 65536
                                || System.nanoTime() > s.leaseUntil) return;
                        if (!s.queue.offer(new Packet(topic, m.getPayload().clone())))
                            setState(s.config.getId(), "队列已满", null);
                    }
                });
        var o = new MqttConnectOptions();
        o.setCleanSession(true);
        o.setAutomaticReconnect(false);
        o.setConnectionTimeout(5);
        o.setKeepAliveInterval(20);
        if (s.config.getUsername() != null && !s.config.getUsername().isBlank())
            o.setUserName(s.config.getUsername());
        char[] pass = secrets.decrypt(s.config.getPasswordEncrypted()).toCharArray();
        try {
            o.setPassword(pass);
            s.client.connect(o);
        } finally {
            Arrays.fill(pass, '\0');
        }
        for (String id : IotThirdPartyConnectionService.devices(s.config.getDeviceIds())) {
            String topic = s.adapter.topic(id);
            var ack = s.client.subscribeWithResponse(topic, 1);
            int[] granted = ack.getGrantedQos();
            if (granted == null || granted.length != 1 || granted[0] < 0 || granted[0] > 2)
                throw new IllegalStateException("供应商未确认订阅成功");
            log.info("[三方MQTT订阅成功] connection={} product={} device={} topic={} qos={}",
                    s.config.getId(), s.product.getId(), id, topic, granted[0]);
        }
        s.generation = UUID.randomUUID().toString();
    }

    MqttClient createClient(String uri, String clientId) throws MqttException {
        return new MqttClient(uri, clientId, new MemoryPersistence());
    }

    @jakarta.annotation.Resource private IotRegisteredDeviceRealtime registeredRealtime;

    private void receive(Session s, Packet packet) throws Exception {
        if (System.nanoTime() > s.leaseUntil
                || !owner.equals(redis.opsForValue().get(lease(s.config.getId())))) return;
        // 停用/撤销发布后不继续消费已经排队的样本。
        var fresh = products.selectById(s.product.getId());
        var cfg = connections.selectById(s.config.getId());
        if (fresh == null
                || fresh.getStatus() != 1
                || cfg == null
                || cfg.getStatus() != 0
                || !Objects.equals(fresh.getThirdPartyConnectionId(), cfg.getId())) return;
        String external = null;
        for (String id : IotThirdPartyConnectionService.devices(s.config.getDeviceIds()))
            if (packet.topic().equals(s.adapter.topic(id))) {
                external = id;
                break;
            }
        if (external == null) return;
        if (rawLogEnabled && log.isInfoEnabled()) {
            // 保留原始字段和值；转义换行及控制字符，避免一条推送伪装成多条日志。
            String json = new String(packet.body(), StandardCharsets.UTF_8)
                    .replace("\r", "\\r").replace("\n", "\\n")
                    .replace("\t", "\\t").replace("\u001b", "\\u001b");
            log.info("[三方MQTT原始推送] tenant={} connection={} product={} device={} topic={} json={}",
                    s.config.getTenantId(), s.config.getId(), s.product.getId(), external, packet.topic(), json);
        }
        // [IOT-DEPLOY] Only configured identities enter realtime/history. Realtime survives legacy projection rejection.
        var registered=registeredRealtime.publish(s.config.getTenantId(),s.config.getId(),external,packet.body());
        if(registered==null)return;
        // [IOT-DEPLOY] Archive the verified device packet before property conversion, including
        // DEVICE_STATE and other supplier events that have no corresponding platform property.
        if (rawMessageStore != null && owner.equals(redis.opsForValue().get(lease(s.config.getId())))) {
            try {
                rawMessageStore.insert(registered.tenant(), registered.connection(), registered.id(),
                        packet.topic(), packet.body());
            } catch (RuntimeException failure) {
                log.warn("[三方MQTT原文入库失败] tenant={} connection={} device={} error={}",
                        registered.tenant(), registered.connection(), registered.id(), failure.getClass().getSimpleName());
            }
        }
        monitoring.onCompleted(s.product.getId(), external, packet.body());
        var obs = s.adapter.convert(packet.topic(), external, packet.body());
        if (obs.isEmpty()) return;
        String identity =
                s.config.getId()
                        + ":"
                        + external
                        + ":"
                        + obs.get().sourceTimestamp()
                        + ":"
                        + new TreeMap<>(obs.get().properties());
        String hash =
                HexFormat.of()
                        .formatHex(
                                MessageDigest.getInstance("SHA-256")
                                        .digest(identity.getBytes(StandardCharsets.UTF_8)));
        String dedup = "iot:third-party:seen:" + hash;
        if (Boolean.TRUE.equals(redis.hasKey(dedup))) return;
        var device = devices.selectById(registered.id());
        var projected = s.model.project(obs.get());
        if (device == null && projected.isEmpty()) return;
        if (device == null) return;
        if (device.getThirdPartyConnectionId() != null
                && !device.getThirdPartyConnectionId().equals(s.config.getId()))
            throw new IllegalStateException("设备来源冲突");
        if (device.getExternalDeviceId() != null
                && !device.getExternalDeviceId().equals(external)) {
            throw new IllegalStateException("供应商设备标识大小写冲突");
        }
        if (device.getThirdPartyConnectionId() == null) {
            device.setThirdPartyConnectionId(s.config.getId());
            device.setExternalDeviceId(external);
            devices.updateById(device);
        }
        if (System.nanoTime() > s.leaseUntil
                || !owner.equals(redis.opsForValue().get(lease(s.config.getId())))) return;
        offline.record(device);
        if (projected.isEmpty()) {
            // A validated DEVICE_STATE is evidence of contact, even if this category has no state property.
            redis.opsForValue().set(dedup, "1", Duration.ofHours(24));
            return;
        }
        obs = projected;
        if (obs.get().properties().keySet().stream().anyMatch(k -> Set.of("heartRate","breathRate","bodyMontion","progress").contains(k)))
            monitoring.recordTelemetry(device, obs.get().reportId(), obs.get().sourceTimestamp());
        var message =
                IotDeviceMessage.requestOf(
                        device.getId(),
                        s.config.getTenantId(),
                        "",
                        "thing.property.post",
                        obs.get().properties());
        message.setId("tp-" + hash.substring(0, 32));
        message.setRequestId(message.getId());
        if (System.nanoTime() > s.leaseUntil
                || !owner.equals(redis.opsForValue().get(lease(s.config.getId())))) return;
        producer.sendDeviceMessage(message);
        redis.opsForValue().set(dedup, "1", Duration.ofHours(24));
        states.compute(
                s.config.getId(),
                (k, old) -> {
                    var n = new HashMap<String, Object>();
                    if (old != null) n.putAll(old);
                    n.put("lastMessageTime", LocalDateTime.now().toString());
                    return n;
                });
    }

    private void disconnect(Session s) {
        if (s == null) return;
        recoveryRegistry.invalidate(s.config.getId());
        s.generation = null;
        if (s.client == null) return;
        try {
            if (s.client.isConnected()) s.client.disconnectForcibly(0, 1000);
            s.client.close();
        } catch (Exception ignored) {
        }
        s.client = null;
        s.queue.clear();
    }

    private void close(Session s) {
        if (s == null) return;
        disconnect(s);
        try {
            redis.execute(RELEASE, List.of(lease(s.config.getId())), owner);
        } catch (Exception ignored) {
        }
    }
}
