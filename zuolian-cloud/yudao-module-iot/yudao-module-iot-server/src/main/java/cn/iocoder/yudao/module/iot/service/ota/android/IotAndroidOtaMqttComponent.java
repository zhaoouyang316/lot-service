package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.core.messagebus.core.IotMessageBus;
import cn.iocoder.yudao.module.iot.core.messagebus.core.IotMessageSubscriber;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.core.topic.ota.IotDeviceOtaProgressReqDTO;
import cn.iocoder.yudao.module.iot.core.topic.ota.IotDeviceOtaUpgradeReqDTO;
import cn.iocoder.yudao.module.iot.core.topic.state.IotDeviceStateUpdateReqDTO;
import cn.iocoder.yudao.module.iot.core.util.IotDeviceMessageUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaTaskRecordMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskRecordStatusEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaFirmwareService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaTaskService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Android OTA 出站 MQTT 组件（EMQX 协议桥）
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 出站客户端模式（D12 定案）：后端单体内置 MQTT 客户端直连 EMQX，不走 iot-gateway。
 *
 * 下行：实现 {@link IotMessageSubscriber} 订阅消息总线 iot_device_message_{serverId}，
 * 消费 thing.ota.upgrade 下行消息 -> 富化（taskId/strategy/downloadToken）-> publish 到
 * {prefix}/android/ota/{deviceKey}/upgrade（QoS1）。
 *
 * 上行：Paho 订阅 {prefix}/android/ota/+/progress（QoS1），转成标准设备消息投递消息总线，
 * 复用现有链路（上线/serverId 记录/消息日志/OTA 状态机回写 iot_device.firmwareId）。
 * version_report 上报触发 {@link IotAndroidOtaDispatchService} 版本比对。
 *
 * 单实例协调：Redis 租约 iot:ota:android:lease，仅租约持有者连接 EMQX 与 publish；
 * 下行 group 带实例后缀（广播），避免多实例竞争消费时消息到达非租约持有者导致丢推。
 *
 * @author 芋道源码
 */
@Component
@Slf4j
public class IotAndroidOtaMqttComponent implements SmartLifecycle, IotMessageSubscriber<IotDeviceMessage> {

    /**
     * Redis 租约键：Android OTA 桥单实例协调
     */
    private static final String LEASE_KEY = "iot:ota:android:lease";

    private static final String TOPIC_MIDDLE = "android/ota/";
    private static final String TOPIC_SUFFIX_UPGRADE = "/upgrade";
    private static final String TOPIC_SUFFIX_PROGRESS = "/progress";
    /**
     * 下行指令包类型（P0 恒 FULL；P1 差分上线后按 baseVersion 匹配 PATCH）
     */
    private static final String PACKAGE_TYPE_FULL = "FULL";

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

    @Resource
    private IotOtaProperties properties;
    @Resource
    private IotMessageBus messageBus;
    @Resource
    private IotDeviceMessageProducer producer;
    @Resource
    private IotDeviceService deviceService;
    @Resource
    private IotOtaTaskService otaTaskService;
    @Resource
    private IotOtaFirmwareService otaFirmwareService;
    @Resource
    private IotOtaTaskRecordMapper otaTaskRecordMapper;
    @Resource
    private IotAndroidOtaDispatchService dispatchService;
    @Resource
    private IotAndroidOtaProgressService progressService;
    @Resource
    private IotOtaDownloadTokenService tokenService;
    @Resource
    private StringRedisTemplate redis;

    private final String owner = UUID.randomUUID().toString();
    private final BlockingQueue<UpstreamPacket> upstreamQueue = new ArrayBlockingQueue<>(500);
    private volatile boolean running;
    private ScheduledExecutorService executor;
    private MqttClient client;
    private volatile long retryAfter;
    private volatile long leaseUntil;

    private record UpstreamPacket(String topic, byte[] body) {
    }

    // ========== SmartLifecycle 生命周期 ==========

    @Override
    public boolean isAutoStartup() {
        return properties.isEnabled();
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.isEnabled()) {
            return;
        }
        running = true;
        // 下行订阅：注册到消息总线（enabled 才注册，避免停用实例的 group 堆积消息）
        messageBus.register(this);
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "iot-android-ota");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::tick, 0, 3, TimeUnit.SECONDS);
        log.info("[AndroidOTA桥启动] broker({}) serverId({}) productKey({}) 上行订阅({})",
                properties.getMqtt().getBrokerUri(), properties.getAndroid().getServerId(),
                properties.getAndroid().getProductKey(), getUpstreamTopicFilter());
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
        try {
            redis.execute(RELEASE, List.of(LEASE_KEY), owner);
        } catch (Exception ignored) {
        }
    }

    // ========== 下行：消息总线订阅 ==========

    @Override
    public String getTopic() {
        return IotDeviceMessageUtils.buildMessageBusGatewayDeviceMessageTopic(
                properties.getAndroid().getServerId());
    }

    /**
     * Group 带实例后缀（广播模式）：多实例部署时每个实例都会收到下行消息，
     * 仅租约持有者执行 publish；避免 group 竞争消费时消息到达非租约持有者导致丢推
     */
    @Override
    public String getGroup() {
        return getTopic() + ":" + owner;
    }

    @Override
    public void onMessage(IotDeviceMessage message) {
        if (!running) {
            return;
        }
        // 只处理 OTA 下行消息，其他消息（理论上不会路由到本桥）忽略
        if (!IotDeviceMessageMethodEnum.OTA_UPGRADE.getMethod().equals(message.getMethod())) {
            log.warn("[onMessage][AndroidOTA桥收到非 OTA 消息 method({})，忽略]", message.getMethod());
            return;
        }
        if (!isLeaseHolder()) {
            log.debug("[onMessage][非租约持有者实例忽略下行消息 deviceId({})]", message.getDeviceId());
            return;
        }
        if (message.getTenantId() != null) {
            TenantUtils.execute(message.getTenantId(), () -> publishDownstream(message));
        } else {
            TenantUtils.executeIgnore(() -> publishDownstream(message));
        }
    }

    /**
     * 富化并发布下行 OTA 指令到 EMQX
     */
    private void publishDownstream(IotDeviceMessage message) {
        try {
            IotDeviceDO device = deviceService.getDeviceFromCache(message.getDeviceId());
            if (device == null) {
                log.warn("[publishDownstream][消息({}) 对应设备不存在，忽略]", message.getId());
                return;
            }
            // 1. 解析基础参数（消息总线反序列化后 params 为 Map，转换回 DTO）
            IotDeviceOtaUpgradeReqDTO params = JsonUtils.convertObject(
                    message.getParams(), IotDeviceOtaUpgradeReqDTO.class);
            if (params == null || StrUtil.isBlank(params.getVersion())) {
                log.error("[publishDownstream][消息({}) params 缺失或 version 为空，忽略]", message.getId());
                return;
            }
            // 2. 反查升级记录与固件，富化 taskId/strategy/downloadToken
            IotOtaTaskRecordDO record = selectInProcessRecord(device.getId());
            IotOtaFirmwareDO firmware = resolveFirmware(device, params, record);
            if (firmware == null) {
                log.error("[publishDownstream][deviceId({}) version({}) 找不到固件，忽略下发]",
                        device.getId(), params.getVersion());
                return;
            }
            Long taskId = record != null ? record.getTaskId() : null;
            Integer strategy = 0;
            if (taskId != null) {
                IotOtaTaskDO task = otaTaskService.getOtaTask(taskId);
                if (task != null && task.getStrategy() != null) {
                    strategy = task.getStrategy();
                }
            }
            // 3. 生成下载令牌，组装 Android 契约 payload
            String token = tokenService.generateToken(device.getId(), firmware.getId(), taskId, device.getTenantId());
            IotDeviceOtaUpgradeReqDTO androidReq = new IotDeviceOtaUpgradeReqDTO();
            androidReq.setVersion(params.getVersion());
            androidReq.setFileUrl(buildDownloadUrl(firmware, token));
            androidReq.setFileSize(params.getFileSize() != null ? params.getFileSize() : firmware.getFileSize());
            androidReq.setFileDigestAlgorithm(params.getFileDigestAlgorithm() != null
                    ? params.getFileDigestAlgorithm() : firmware.getFileDigestAlgorithm());
            androidReq.setFileDigestValue(params.getFileDigestValue() != null
                    ? params.getFileDigestValue() : firmware.getFileDigestValue());
            androidReq.setTaskId(taskId);
            androidReq.setStrategy(strategy);
            androidReq.setPackageType(PACKAGE_TYPE_FULL);
            androidReq.setDownloadToken(token);
            androidReq.setCurrentVersion(selectDeviceVersion(device));
            // 4. 发布到 EMQX（QoS1）
            publishMqttMessage(buildDownstreamTopic(device.getDeviceName()), JsonUtils.toJsonString(androidReq));
            log.info("[publishDownstream][deviceId({}) deviceKey({}) 已下发升级指令 taskId({}) version({}) strategy({})]",
                    device.getId(), device.getDeviceName(), taskId, params.getVersion(), strategy);
        } catch (Exception e) {
            // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
            log.error("[publishDownstream][AndroidOTA下行消息({}) 发布失败]", message.getId(), e);
        }
    }

    // ========== 上行：EMQX 订阅与处理 ==========

    private void tick() {
        if (!running) {
            return;
        }
        try {
            TenantUtils.executeIgnore(this::reconcile);
        } catch (Exception e) {
            // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
            log.error("[tick][AndroidOTA桥协调失败]", e);
        }
    }

    private void reconcile() {
        // 1. 租约协调：仅持有者连接 EMQX
        boolean held = Boolean.TRUE.equals(redis.opsForValue()
                .setIfAbsent(LEASE_KEY, owner, Duration.ofSeconds(30)))
                || Long.valueOf(1L).equals(redis.execute(RENEW, List.of(LEASE_KEY), owner));
        if (!held) {
            if (client != null && client.isConnected()) {
                log.info("[reconcile][其他实例持有 AndroidOTA租约，本实例断开连接]");
                disconnect();
            }
            return;
        }
        leaseUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        // 2. 连接管理：断线后 15 秒退避重试
        if (client == null || !client.isConnected()) {
            if (System.currentTimeMillis() < retryAfter) {
                return;
            }
            try {
                connect();
            } catch (Exception e) {
                disconnect();
                retryAfter = System.currentTimeMillis() + 15000;
                log.error("[reconcile][AndroidOTA桥连接 EMQX({}) 失败，15 秒后重试]",
                        properties.getMqtt().getBrokerUri(), e);
                return;
            }
        }
        // 3. 消费上行队列（Paho 回调线程仅入队，本线程串行处理）
        for (int i = 0; i < 50; i++) {
            UpstreamPacket packet = upstreamQueue.poll();
            if (packet == null) {
                break;
            }
            try {
                handleUpstream(packet);
            } catch (Exception e) {
                log.error("[reconcile][AndroidOTA上行消息处理失败 topic({})]", packet.topic(), e);
            }
        }
    }

    private void connect() throws MqttException {
        disconnect();
        client = new MqttClient(properties.getMqtt().getBrokerUri(),
                "iot-android-ota-" + owner.substring(0, 8), new MemoryPersistence());
        // Paho 同步订阅默认可能无限等待；连接/订阅失败交由 tick 协调任务重试
        client.setTimeToWait(10000);
        client.setCallback(new MqttCallback() {

            @Override
            public void connectionLost(Throwable cause) {
                log.warn("[connectionLost][AndroidOTA桥与 EMQX 连接中断，等待 tick 重连 cause({})]",
                        cause == null ? "" : cause.getMessage());
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                // 丢弃保留消息与超大消息；非租约期间的消息也丢弃
                if (message.isRetained() || message.getPayload().length > 65536
                        || System.nanoTime() > leaseUntil) {
                    return;
                }
                if (!upstreamQueue.offer(new UpstreamPacket(topic, message.getPayload().clone()))) {
                    log.warn("[messageArrived][AndroidOTA上行队列已满，丢弃 topic({}) 消息]", topic);
                }
            }
        });
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(false);
        options.setConnectionTimeout(5);
        options.setKeepAliveInterval(20);
        if (StrUtil.isNotBlank(properties.getMqtt().getUsername())) {
            options.setUserName(properties.getMqtt().getUsername());
        }
        if (StrUtil.isNotBlank(properties.getMqtt().getPassword())) {
            options.setPassword(properties.getMqtt().getPassword().toCharArray());
        }
        client.connect(options);
        // 订阅上行 progress topic（通配所有 deviceKey），校验 Broker 确认
        String filter = getUpstreamTopicFilter();
        var ack = client.subscribeWithResponse(filter, 1);
        int[] granted = ack.getGrantedQos();
        if (granted == null || granted.length != 1 || granted[0] < 0 || granted[0] > 2) {
            throw new IllegalStateException("EMQX 未确认订阅成功：" + filter);
        }
        log.info("[connect][AndroidOTA桥已连接 EMQX 并订阅 topic({}) qos({})]", filter, granted[0]);
    }

    private void disconnect() {
        if (client == null) {
            return;
        }
        try {
            if (client.isConnected()) {
                client.disconnectForcibly(0, 1000);
            }
            client.close();
        } catch (Exception ignored) {
        }
        client = null;
        upstreamQueue.clear();
    }

    /**
     * 处理上行 MQTT 消息：定位设备 -> 转标准设备消息投递消息总线（复用现有处理链路）
     */
    private void handleUpstream(UpstreamPacket packet) {
        // 1. 解析 deviceKey
        String deviceKey = parseDeviceKey(packet.topic());
        if (StrUtil.isBlank(deviceKey)) {
            log.warn("[handleUpstream][无法从 topic({}) 解析 deviceKey，忽略]", packet.topic());
            return;
        }
        // 2. 解析 payload
        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload =
                progressService.parse(new String(packet.body(), StandardCharsets.UTF_8));
        if (payload == null) {
            return;
        }
        // 3. 查设备（桥为后台线程无登录上下文，忽略租户隔离按 productKey+deviceKey 定位）
        IotDeviceDO device = TenantUtils.executeIgnore(() ->
                deviceService.getDeviceFromCache(properties.getAndroid().getProductKey(), deviceKey));
        if (device == null) {
            log.warn("[handleUpstream][deviceKey({}) 未在产品({}) 下注册，忽略上报]",
                    deviceKey, properties.getAndroid().getProductKey());
            return;
        }
        // 4. 恢复租户上下文处理
        TenantUtils.execute(device.getTenantId(), () -> doHandleUpstream(device, payload));
    }

    private void doHandleUpstream(IotDeviceDO device,
                                  IotAndroidOtaProgressService.AndroidOtaProgressPayload payload) {
        String serverId = properties.getAndroid().getServerId();
        // 情况一：版本上报（设备启动必查）-> 上线 + 版本比对触发下发
        if (progressService.isVersionReport(payload)) {
            IotDeviceMessage stateMessage = IotDeviceMessage.requestOf(device.getId(), device.getTenantId(), serverId,
                    IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod(),
                    new IotDeviceStateUpdateReqDTO(IotDeviceStateEnum.ONLINE.getState()));
            producer.sendDeviceMessage(stateMessage);
            try {
                dispatchService.handleVersionReport(device, payload.getCurrentVersion());
            } catch (Exception e) {
                log.error("[doHandleUpstream][deviceId({}) 版本比对失败]", device.getId(), e);
            }
            return;
        }
        // 情况二：升级进度 -> 转标准 thing.ota.progress 消息（走现有 OTA 状态机）
        IotDeviceOtaProgressReqDTO progressReqDTO = progressService.convert(device, payload);
        if (progressReqDTO == null) {
            return;
        }
        IotDeviceMessage message = IotDeviceMessage.requestOf(device.getId(), device.getTenantId(), serverId,
                IotDeviceMessageMethodEnum.OTA_PROGRESS.getMethod(), progressReqDTO);
        producer.sendDeviceMessage(message);
    }

    // ========== Topic 与富化辅助 ==========

    /**
     * 上行订阅过滤器：{prefix}/android/ota/+/progress
     */
    String getUpstreamTopicFilter() {
        return topicPrefix() + TOPIC_MIDDLE + "+" + TOPIC_SUFFIX_PROGRESS;
    }

    /**
     * 下行发布 topic：{prefix}/android/ota/{deviceKey}/upgrade
     */
    String buildDownstreamTopic(String deviceKey) {
        return topicPrefix() + TOPIC_MIDDLE + deviceKey + TOPIC_SUFFIX_UPGRADE;
    }

    /**
     * 从上行 topic 解析 deviceKey：{prefix}/android/ota/{deviceKey}/progress
     *
     * @return deviceKey，格式不符返回 null
     */
    static String parseDeviceKey(String topic) {
        if (topic == null || !topic.endsWith(TOPIC_SUFFIX_PROGRESS)) {
            return null;
        }
        String[] parts = topic.split("/");
        if (parts.length < 3) {
            return null;
        }
        return parts[parts.length - 2];
    }

    private String topicPrefix() {
        String prefix = properties.getMqtt().getTopicPrefix();
        if (prefix == null) {
            return "";
        }
        prefix = prefix.trim();
        if (prefix.startsWith("/")) {
            prefix = prefix.substring(1);
        }
        if (!prefix.isEmpty() && !prefix.endsWith("/")) {
            prefix = prefix + "/";
        }
        return prefix;
    }

    private boolean isLeaseHolder() {
        return owner.equals(redis.opsForValue().get(LEASE_KEY));
    }

    private IotOtaTaskRecordDO selectInProcessRecord(Long deviceId) {
        List<IotOtaTaskRecordDO> records = otaTaskRecordMapper.selectListByDeviceIdAndStatus(
                deviceId, IotOtaTaskRecordStatusEnum.IN_PROCESS_STATUSES);
        if (records == null || records.isEmpty()) {
            return null;
        }
        return records.get(0);
    }

    private IotOtaFirmwareDO resolveFirmware(IotDeviceDO device, IotDeviceOtaUpgradeReqDTO params,
                                             IotOtaTaskRecordDO record) {
        if (record != null && record.getFirmwareId() != null) {
            IotOtaFirmwareDO firmware = otaFirmwareService.getOtaFirmware(record.getFirmwareId());
            if (firmware != null) {
                return firmware;
            }
        }
        return otaFirmwareService.getOtaFirmwareByProductIdAndVersion(device.getProductId(), params.getVersion());
    }

    /**
     * 下载地址：publicBaseUrl 非空时组装 v2-pass 下载端点（带 token），否则回退固件原始 fileUrl
     */
    private String buildDownloadUrl(IotOtaFirmwareDO firmware, String token) {
        String baseUrl = properties.getDownload().getPublicBaseUrl();
        if (StrUtil.isNotBlank(baseUrl)) {
            return StrUtil.removeSuffix(baseUrl.trim(), "/")
                    + "/v2-pass/iot/ota/download?token=" + token;
        }
        return firmware.getFileUrl();
    }

    /**
     * 设备当前固件版本（下发指令参考字段）
     */
    private String selectDeviceVersion(IotDeviceDO device) {
        if (device.getFirmwareId() == null) {
            return null;
        }
        IotOtaFirmwareDO firmware = otaFirmwareService.getOtaFirmware(device.getFirmwareId());
        return firmware != null ? firmware.getVersion() : null;
    }

    /**
     * 发布 MQTT 消息（QoS1）
     */
    void publishMqttMessage(String topic, String payload) throws MqttException {
        if (client == null || !client.isConnected()) {
            throw new IllegalStateException("AndroidOTA桥未连接 EMQX，无法发布 topic(" + topic + ")");
        }
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        client.publish(topic, message);
    }

    /**
     * 供单测与运维状态查询：当前是否持有租约
     */
    boolean isRunningAndLeased() {
        return running && Objects.equals(owner, redis.opsForValue().get(LEASE_KEY));
    }

}
