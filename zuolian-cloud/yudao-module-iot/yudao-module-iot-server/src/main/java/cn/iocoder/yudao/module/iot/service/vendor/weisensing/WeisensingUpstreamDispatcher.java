package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.core.mq.message.IotDeviceMessage;
import cn.iocoder.yudao.module.iot.core.mq.producer.IotDeviceMessageProducer;
import cn.iocoder.yudao.module.iot.core.topic.state.IotDeviceStateUpdateReqDTO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingDeviceInfoDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingAlarmRecordMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingDeviceInfoMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota.WeisensingOtaSessionService;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingFrameConsumer;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionListener;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import io.netty.channel.Channel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 维森上行帧分发器：三态识别门禁 → 租户上下文 → 按命令码路由（§5.2/§5.3）。
 *
 * <p>IO 线程仅做提交（Netty EventLoop 不做 DB/消息总线阻塞操作）；业务线程池固定容量队列，
 * 满载丢弃并计数（设备风暴保护，IOT-16）。
 *
 * <p>处理链（本期 m1-5 范围）：
 * <ul>
 * <li>0x01 设备信息 → device_info upsert + OTA 版本观测（§6.6 VERIFIED 钩子）</li>
 * <li>0x02 心跳 → device_info upsert（server_address 回显留存）+ OTA 版本观测 + 回 0x71</li>
 * <li>0x03 时间请求 → 回 0x64（14B ASCII 本地时间）</li>
 * <li>0x04 体征 → thing.property.post + 告警判定（BED_ABNORMAL/LIQUID）+ 回 0x67（2 分钟节流）</li>
 * <li>0x07 在离床 → 跳变告警（OFF_BED/ON_BED）+ isBed 属性 + 回 0x72</li>
 * <li>0x0C/0x0F → 呼叫/SOS 告警 + call/sos 属性</li>
 * <li>0x08/0x10/0x11/0x18/0x01/0x02 → 命令应答匹配 ACKED（WeisensingCommandService，§5.5-5）</li>
 * <li>0x0A 请求固件包 → OTA 逐包应答 0x68（WeisensingOtaSessionService，§6.4）</li>
 * <li>0x0B 主动请求升级 → PENDING 会话触发 0x66（仅 WiFi，§6.1）</li>
 * </ul>
 *
 * <p>上下线：首个已识别帧发 thing.state.update ONLINE（进程内去重）；仅「断开连接仍是当前会话」
 * 才经 {@link WeisensingSessionListener} 走 OFFLINE（被顶替旧连接不触发，ServerHandler 门禁）；
 * OFFLINE 发布前复查会话注册表有无活跃新连接，并与 ONLINE 按 SC 条纹锁串行化——三重防护
 * 「重连/顶替竞态导致 OFFLINE 覆盖 ONLINE 后被去重集永久挡住」的状态卡死（2026-12-02 修复）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingDeviceRegistry（识别）、WeisensingSessionRegistry（下线前会话活性复查）、
 *               IotDeviceMessageProducer（消息总线）、WeisensingCommandService（应答匹配）、
 *               WeisensingOtaSessionService（OTA 状态机）、
 *               WeisensingDeviceInfoMapper / WeisensingAlarmRecordMapper（业务表）
 * config: yudao.iot.weisensing.upstream-threads / alarm-cooldown-seconds / vital-ack-interval-seconds
 * state: 进程内存（在线去重标记 / 在离床基线 / 告警冷却，重启重建无持久化语义）
 * idempotency: ONLINE 经进程内 onlineNotified 去重（消费侧 updateDeviceState 直写、无幂等跳过）；
 *              device_info upsert 幂等
 * failure: 单帧处理异常仅记日志不断会话；宽限期过期关闭连接（D10 防伪造占内存）
 * verification: WeisensingUpstreamDispatcherTest（同步执行器 + 全假依赖）/ WeisensingServerHandlerTest
 */
@Slf4j
@Component
public class WeisensingUpstreamDispatcher implements WeisensingFrameConsumer, WeisensingSessionListener {

    /** 0x64 时间同步 DATA：yyyyMMddHHmmss ASCII。 */
    private static final DateTimeFormatter TIME_SYNC_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 上行队列容量（满载丢弃 + 计数，防设备风暴拖垮内存）。 */
    private static final int UPSTREAM_QUEUE_CAPACITY = 1000;
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    @Resource
    private WeisensingDeviceRegistry deviceRegistry;
    @Resource
    private WeisensingSessionRegistry sessionRegistry;
    @Resource
    private IotDeviceMessageProducer deviceMessageProducer;
    @Resource
    private WeisensingDeviceInfoMapper deviceInfoMapper;
    @Resource
    private WeisensingAlarmRecordMapper alarmRecordMapper;
    @Resource
    private WeisensingCommandService commandService;
    @Resource
    private WeisensingOtaSessionService otaSessionService;
    @Resource
    private WeisensingRealtimePublisher realtimePublisher;

    /** 业务线程数（体征在床 5s/包 × 设备量，DB 写毫秒级，默认 4 充裕）。 */
    @Value("${yudao.iot.weisensing.upstream-threads:4}")
    private int upstreamThreads = 4;
    /**
     * 同设备同类型告警冷却（秒）。
     *
     * <p>设计 §5.3 仅给判定规则未给节流；在床 5s/包（Q5）下 Liquid/IsBed=2 持续异常会 5s 一条
     * 刷爆告警表——默认 60s 一条（进程内存，重启后同告警可再报一次，可容忍）。
     */
    @Value("${yudao.iot.weisensing.alarm-cooldown-seconds:60}")
    private int alarmCooldownSeconds = 60;

    /**
     * 0x67 体征确认间隔（秒）。在床 5s/包逐帧回执徒增流量；2026-11-17 用户拍板
     * （厂商联调确认设备不依赖逐帧确认）：累计 2 分钟回一次即可，默认 120。
     */
    @Value("${yudao.iot.weisensing.vital-ack-interval-seconds:120}")
    private int vitalAckIntervalSeconds = 120;

    private Executor executor;
    /** 已通知上线的 SC（ONLINE 去重；断开时移除，重连首帧重新上线）。 */
    private final Set<Long> onlineNotified = ConcurrentHashMap.newKeySet();
    /**
     * 上下线发布条纹锁（固定 64 条，按 SC 取模）：把 notifyOnline 与 onSessionClosed 的
     * 「去重/活性检查 + 状态发布」临界区串行化，闭合异步 OFFLINE 覆盖新连接 ONLINE 的竞态窗口
     * （2026-12-02 修复 C；同 SC 必落同一把锁，异 SC 互不阻塞）。
     */
    private final Object[] stateLocks = new Object[64];

    {
        for (int i = 0; i < stateLocks.length; i++) {
            stateLocks[i] = new Object();
        }
    }
    /** 在离床基线（deviceId → 最近 bedStatus，0x07 跳变告警判定；重启后由下一帧重建）。 */
    private final Map<Long, Integer> lastBedStatus = new ConcurrentHashMap<>();
    /** 告警冷却（deviceId:alarmType → 上次告警毫秒）。 */
    private final Map<String, Long> alarmCooldown = new ConcurrentHashMap<>();
    /** 体征确认节流（deviceId → 上次 0x67 毫秒；进程内存，重启后首帧即回）。 */
    private final Map<Long, Long> vitalAckThrottle = new ConcurrentHashMap<>();
    /** 上行总帧数（IOT-16）。 */
    private final AtomicLong totalFrames = new AtomicLong();
    /** 宽限期丢弃帧数（IOT-16）。 */
    private final AtomicLong droppedInGrace = new AtomicLong();
    /** 队列满丢弃帧数（IOT-16）。 */
    private final AtomicLong rejectedUpstream = new AtomicLong();
    private Clock clock = Clock.systemDefaultZone();

    /** 测试注入时钟（告警冷却判定）。 */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    /** 测试注入同步执行器（避免异步竞态）。 */
    void setExecutor(Executor executor) {
        this.executor = executor;
    }

    @PostConstruct
    void initExecutor() {
        if (executor != null) {
            return; // 测试已注入
        }
        this.executor = new ThreadPoolExecutor(
                upstreamThreads, upstreamThreads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(UPSTREAM_QUEUE_CAPACITY),
                r -> {
                    Thread thread = new Thread(r, "weisensing-upstream-" + THREAD_SEQ.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                (r, pool) -> {
                    rejectedUpstream.incrementAndGet();
                    log.warn("[维森上行队列满丢弃] 容量 {}（设备风暴保护，IOT-16）", UPSTREAM_QUEUE_CAPACITY);
                });
    }

    @PreDestroy
    void shutdown() {
        if (executor instanceof ExecutorService service) {
            service.shutdown();
        }
    }

    public long getTotalFrames() {
        return totalFrames.get();
    }

    public long getDroppedInGrace() {
        return droppedInGrace.get();
    }

    public long getRejectedUpstream() {
        return rejectedUpstream.get();
    }

    // ========== 入口：IO 线程提交业务线程池 ==========

    @Override
    public void accept(Channel channel, WeisensingFrame frame) {
        totalFrames.incrementAndGet();
        try {
            executor.execute(() -> {
                try {
                    dispatch(channel, frame);
                } catch (Exception e) {
                    // 吸取 collector:138 教训：异常日志必须带 message 与堆栈
                    log.error("[维森上行处理失败] sc={} cmd=0x{}", frame.scCode(),
                            Integer.toHexString(frame.cmd() & 0xFF), e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // 拒绝处理器已计数 + 日志
        }
    }

    // ========== 三态识别门禁 ==========

    private void dispatch(Channel channel, WeisensingFrame frame) {
        // 注：JDK 17 的 switch 模式匹配是预览特性，此处用 instanceof 链（sealed 三态穷尽）
        WeisensingDeviceRegistry.Result result = deviceRegistry.resolve(frame.scCode());
        if (result instanceof WeisensingDeviceRegistry.Result.Known known) {
            handleKnown(channel, frame, known.identity());
        } else if (result instanceof WeisensingDeviceRegistry.Result.UnknownInGrace grace) {
            droppedInGrace.incrementAndGet();
            log.debug("[维森宽限期帧丢弃] sc={} cmd=0x{} 剩余 {}ms（录入生效即恢复，§5.2）",
                    frame.scCode(), Integer.toHexString(frame.cmd() & 0xFF), grace.remainingMillis());
        } else if (result instanceof WeisensingDeviceRegistry.Result.UnknownExpired) {
            handleUnknownExpired(channel, frame);
        } else {
            log.warn("[维森识别结果未覆盖] {}", result);
        }
    }

    private void handleUnknownExpired(Channel channel, WeisensingFrame frame) {
        log.warn("[维森未知SC宽限期过期，关闭连接] sc={} remote={}（D10：防伪造连接占内存）",
                frame.scCode(), channel.remoteAddress());
        channel.close();
    }

    // ========== 已识别设备：租户上下文 + 命令分发 ==========

    private void handleKnown(Channel channel, WeisensingFrame frame,
                             WeisensingDeviceRegistry.DeviceIdentity identity) {
        TenantUtils.execute(identity.tenantId(), () -> {
            notifyOnline(frame.scCode(), identity);
            int cmd = frame.cmd() & 0xFF;
            switch (cmd) {
                case WeisensingProtocolConstants.CMD_DEVICE_INFO -> handleDeviceInfo(frame, identity);
                case WeisensingProtocolConstants.CMD_HEARTBEAT -> handleHeartbeat(channel, frame, identity);
                case WeisensingProtocolConstants.CMD_TIME_SYNC_REQ ->
                        reply(channel, frame, WeisensingProtocolConstants.CMD_TIME_SYNC, timeSyncData());
                case WeisensingProtocolConstants.CMD_VITAL_SIGN -> handleVitalSign(channel, frame, identity);
                case WeisensingProtocolConstants.CMD_BED_STATE -> handleBedState(channel, frame, identity);
                case WeisensingProtocolConstants.CMD_CALL -> handleAlarmEvent(frame, identity,
                        WeisensingAlarmRecordDO.ALARM_TYPE_CALL, 1, "call", "0x0C");
                case WeisensingProtocolConstants.CMD_SOS -> handleAlarmEvent(frame, identity,
                        WeisensingAlarmRecordDO.ALARM_TYPE_SOS, 2, "sos", "0x0F");
                // 命令应答帧（§5.5-5）：匹配最近 SENT → ACKED（无待答命令时静默）
                case WeisensingProtocolConstants.CMD_REBOOT_ACK,
                        WeisensingProtocolConstants.CMD_ACK_SERVER_ADDR,
                        WeisensingProtocolConstants.CMD_ACK_WIFI,
                        WeisensingProtocolConstants.CMD_ACK_IP_MODE ->
                        commandService.markAcked(identity.deviceId(), frame.cmd() & 0xFF, frame.data());
                // OTA（§6.1）：0x0A 逐包应答 0x68；0x0B PENDING 会话触发 0x66（仅 WiFi）
                case WeisensingProtocolConstants.CMD_OTA_REQUEST_PACK ->
                        handleOtaPackRequest(channel, frame, identity);
                case WeisensingProtocolConstants.CMD_OTA_REQUEST_UPGRADE ->
                        otaSessionService.handleAnnounceRequest(identity, frame.data());
                default -> log.debug("[维森命令未接入] cmd=0x{}（P1/P2 命令）", Integer.toHexString(cmd));
            }
        });
    }

    // ---------- 0x01 设备基本信息 ----------

    private void handleDeviceInfo(WeisensingFrame frame, WeisensingDeviceRegistry.DeviceIdentity identity) {
        WeisensingPayloadParsers.DeviceInfo info = WeisensingPayloadParsers.parseDeviceInfo(frame.data());
        if (info == null) {
            log.warn("[维森设备信息解析失败] sc={} dataLen={}", frame.scCode(), frame.data().length);
            return;
        }
        upsertDeviceInfo(identity, info, null);
        // 0x01 同时是 0x61 查询命令的应答（§5.5-5；无待答命令时静默）
        commandService.markAcked(identity.deviceId(), 0x01, frame.data());
        // OTA 升级结果验证（§6.6）：COMPLETE 会话版本比对 → VERIFIED/FAILED
        otaSessionService.markVersionObserved(identity.deviceId(), info.appVersion());
    }

    // ---------- 0x02 状态心跳 ----------

    private void handleHeartbeat(Channel channel, WeisensingFrame frame,
                                 WeisensingDeviceRegistry.DeviceIdentity identity) {
        WeisensingPayloadParsers.Heartbeat heartbeat = WeisensingPayloadParsers.parseHeartbeat(frame.data());
        if (heartbeat == null) {
            log.warn("[维森心跳解析失败] sc={} dataLen={}", frame.scCode(), frame.data().length);
        } else {
            upsertDeviceInfo(identity, null, heartbeat);
            // OTA 升级结果验证（§6.6）：设备重启后首拍心跳携带新版本
            otaSessionService.markVersionObserved(identity.deviceId(), heartbeat.appVersion());
            // 实时事件（§5.4）：heartbeat（服务器指向回显，运维观测）
            Map<String, Object> hbMessage = new LinkedHashMap<>();
            if (heartbeat.appVersion() != null) {
                hbMessage.put("appVersion", heartbeat.appVersion());
            }
            if (heartbeat.serverAddress() != null) {
                hbMessage.put("serverAddress", heartbeat.serverAddress());
            }
            if (heartbeat.serverPort() != null) {
                hbMessage.put("serverPort", heartbeat.serverPort());
            }
            hbMessage.put("deviceTime", frame.time());
            realtimePublisher.publish(identity, "heartbeat", "0x02", hbMessage);
        }
        // 0x02 同时是 0x62 查询命令的应答（§5.5-5；无待答命令时静默）
        commandService.markAcked(identity.deviceId(), 0x02, frame.data());
        reply(channel, frame, WeisensingProtocolConstants.CMD_ACK_HEARTBEAT, new byte[0]);
    }

    // ---------- 0x0A 请求固件包 → 0x68（OTA §6.4） ----------

    private void handleOtaPackRequest(Channel channel, WeisensingFrame frame,
                                      WeisensingDeviceRegistry.DeviceIdentity identity) {
        byte[] data = otaSessionService.handlePacketRequest(identity, frame);
        if (data == null) {
            return; // 校验链失败静默丢弃（协议无 NACK，§6.4）
        }
        // 最后包应答置 COMPLETE 后设备将断连重启：isActive 复查，写失败由设备重发 0x0A 续传
        reply(channel, frame, WeisensingProtocolConstants.CMD_OTA_DATA, data);
    }

    /** 0x01/0x02 字段级合并 upsert（结构互补：0x01 偏出厂/网络，0x02 偏 WiFi/服务器指向）。 */
    private void upsertDeviceInfo(WeisensingDeviceRegistry.DeviceIdentity identity,
                                  WeisensingPayloadParsers.DeviceInfo info,
                                  WeisensingPayloadParsers.Heartbeat heartbeat) {
        WeisensingDeviceInfoDO row = deviceInfoMapper.selectByDeviceId(identity.deviceId());
        boolean insert = row == null;
        if (insert) {
            row = new WeisensingDeviceInfoDO();
            row.setDeviceId(identity.deviceId());
            row.setScCode(identity.scCode());
        }
        if (info != null) {
            if (info.productionDate() != null) row.setProductionDate(info.productionDate());
            if (info.appVersion() != null) row.setAppVersion(info.appVersion());
            if (info.bootVersion() != null) row.setBootVersion(info.bootVersion());
            if (info.wifiMac() != null) row.setWifiMac(info.wifiMac());
            if (info.bluetoothMac() != null) row.setBluetoothMac(info.bluetoothMac());
            if (info.iccid() != null) row.setIccid(info.iccid());
            if (info.networkType() != null) row.setNetworkType(info.networkType());
            if (info.bloodPressureAuthorized() != null) row.setBloodPressureAuthorized(info.bloodPressureAuthorized());
            if (info.sleepAuthorized() != null) row.setSleepAuthorized(info.sleepAuthorized());
            if (info.sensorStatus() != null) row.setSensorStatus(info.sensorStatus());
            if (info.wifiIpMode() != null) row.setWifiIpMode(info.wifiIpMode());
            if (info.wifiIp() != null) row.setWifiIp(info.wifiIp());
            if (info.wifiNetmask() != null) row.setWifiNetmask(info.wifiNetmask());
            if (info.wifiGateway() != null) row.setWifiGateway(info.wifiGateway());
        }
        if (heartbeat != null) {
            if (heartbeat.appVersion() != null) row.setAppVersion(heartbeat.appVersion());
            if (heartbeat.bootVersion() != null) row.setBootVersion(heartbeat.bootVersion());
            if (heartbeat.wifiSsid() != null) row.setWifiSsid(heartbeat.wifiSsid());
            if (heartbeat.serverAddress() != null) row.setServerAddress(heartbeat.serverAddress());
            if (heartbeat.serverPort() != null) row.setServerPort(heartbeat.serverPort());
            if (heartbeat.networkType() != null) row.setNetworkType(heartbeat.networkType());
            if (heartbeat.bloodPressureAuthorized() != null) row.setBloodPressureAuthorized(heartbeat.bloodPressureAuthorized());
            if (heartbeat.sleepAuthorized() != null) row.setSleepAuthorized(heartbeat.sleepAuthorized());
            if (heartbeat.sensorStatus() != null) row.setSensorStatus(heartbeat.sensorStatus());
            row.setLastHeartbeatTime(LocalDateTime.now(clock));
        }
        if (insert) {
            deviceInfoMapper.insert(row);
        } else {
            deviceInfoMapper.updateById(row);
        }
    }

    // ---------- 0x03 时间同步请求 → 0x64 ----------

    private static byte[] timeSyncData() {
        return LocalDateTime.now().format(TIME_SYNC_FORMAT).getBytes(StandardCharsets.US_ASCII);
    }

    // ---------- 0x04 实时体征 ----------

    private void handleVitalSign(Channel channel, WeisensingFrame frame,
                                 WeisensingDeviceRegistry.DeviceIdentity identity) {
        WeisensingPayloadParsers.VitalSign vital = WeisensingPayloadParsers.parseVitalSign(frame.data());
        if (vital == null) {
            log.warn("[维森体征解析失败] sc={} dataLen={}", frame.scCode(), frame.data().length);
            ackVitalThrottled(channel, frame, identity);
            return;
        }
        // thing.property.post（历史/规则链路；物模型校验在消费侧，§5.3 属性标识符沿用现有物模型）
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("number", vital.sequence());
        properties.put("isBed", vital.bedStatus());
        if (vital.heartRate() != null) {
            properties.put("heartRate", vital.heartRate());
        }
        if (vital.breathRate() != null) {
            properties.put("breathRate", vital.breathRate());
        }
        if (vital.bodyMotion() != null) {
            properties.put("bodyMontion", vital.bodyMotion()); // 沿用现有物模型拼写（§5.3）
        }
        if (vital.liquid() != null) {
            properties.put("liquid", vital.liquid());
        }
        if (vital.temperatureCelsius() != null) {
            properties.put("temperature", vital.temperatureCelsius());
        }
        postProperty(identity, properties);
        // 实时事件（§5.4）：signs（与物模型字段同构 + 设备时间）
        Map<String, Object> realtime = new LinkedHashMap<>(properties);
        realtime.put("deviceTime", frame.time());
        realtimePublisher.publish(identity, "signs", "0x04", realtime);
        // 告警判定（§5.3）：IsBed=2 在床异常；Liquid 1/2 液体
        Map<String, Object> detail = vitalDetail(vital);
        if (vital.bedStatus() == 2) {
            publishAlarmIfSaved(identity, "0x04", WeisensingAlarmRecordDO.ALARM_TYPE_BED_ABNORMAL, 1,
                    detail, frame.time());
        }
        if (vital.liquid() != null && (vital.liquid() == 1 || vital.liquid() == 2)) {
            publishAlarmIfSaved(identity, "0x04", WeisensingAlarmRecordDO.ALARM_TYPE_LIQUID, 1,
                    detail, frame.time());
        }
        ackVitalThrottled(channel, frame, identity);
    }

    /** 0x67 体征确认节流回执：2 分钟内至多一次（vital-ack-interval-seconds，镜像告警冷却口径）。 */
    private void ackVitalThrottled(Channel channel, WeisensingFrame frame,
                                   WeisensingDeviceRegistry.DeviceIdentity identity) {
        long now = clock.millis();
        Long last = vitalAckThrottle.get(identity.deviceId());
        if (last != null && now - last < vitalAckIntervalSeconds * 1000L) {
            return; // 节流期内不回执（设备不依赖逐帧确认，2026-11-17 用户拍板）
        }
        vitalAckThrottle.put(identity.deviceId(), now);
        reply(channel, frame, WeisensingProtocolConstants.CMD_ACK_VITAL, new byte[0]);
    }

    private static Map<String, Object> vitalDetail(WeisensingPayloadParsers.VitalSign vital) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("sequence", vital.sequence());
        detail.put("bedStatus", vital.bedStatus());
        if (vital.heartRate() != null) {
            detail.put("heartRate", vital.heartRate());
        }
        if (vital.breathRate() != null) {
            detail.put("breathRate", vital.breathRate());
        }
        if (vital.liquid() != null) {
            detail.put("liquid", vital.liquid());
        }
        return detail;
    }

    // ---------- 0x07 在离床 ----------

    private void handleBedState(Channel channel, WeisensingFrame frame,
                                WeisensingDeviceRegistry.DeviceIdentity identity) {
        byte[] data = frame.data();
        Integer bed = data.length >= 1 ? data[0] & 0xFF : null;
        if (bed == null) {
            log.warn("[维森在离床空载荷] sc={}", frame.scCode());
            return;
        }
        // 跳变告警（§5.3）：首帧仅建基线不告警（服务器重启/设备首报）
        Integer previous = lastBedStatus.put(identity.deviceId(), bed);
        if (previous != null && !previous.equals(bed)) {
            String alarmType = bed == 1
                    ? WeisensingAlarmRecordDO.ALARM_TYPE_ON_BED
                    : WeisensingAlarmRecordDO.ALARM_TYPE_OFF_BED;
            publishAlarmIfSaved(identity, "0x07", alarmType, 1,
                    Map.of("from", previous, "to", bed), frame.time());
        }
        postProperty(identity, Map.of("isBed", bed));
        realtimePublisher.publish(identity, "onbed", "0x07",
                Map.of("isBed", bed, "deviceTime", frame.time()));
        reply(channel, frame, WeisensingProtocolConstants.CMD_ACK_BED_STATE, new byte[0]);
    }

    // ---------- 0x0C 呼叫 / 0x0F SOS ----------

    private void handleAlarmEvent(WeisensingFrame frame, WeisensingDeviceRegistry.DeviceIdentity identity,
                                  String alarmType, int level, String propertyKey, String cmd) {
        byte[] data = frame.data();
        if (data.length < 1) {
            log.warn("[维森{}空载荷] sc={}", alarmType, frame.scCode());
            return;
        }
        int raw = data[0] & 0xFF;
        publishAlarmIfSaved(identity, cmd, alarmType, level, Map.of("raw", raw), frame.time());
        postProperty(identity, Map.of(propertyKey, raw));
    }

    // ---------- 告警写入（冷却节流）与实时告警事件 ----------

    /** 入库成功（未命中冷却）才发实时告警事件：与告警表同一节流口径，防 5s/包刷屏（§5.3）。 */
    private void publishAlarmIfSaved(WeisensingDeviceRegistry.DeviceIdentity identity, String cmd,
                                     String alarmType, int level, Map<String, Object> detail,
                                     long deviceTimeEpochSecond) {
        if (!saveAlarm(identity, alarmType, level, detail, deviceTimeEpochSecond)) {
            return;
        }
        Map<String, Object> message = new LinkedHashMap<>(detail);
        message.put("alarmType", alarmType);
        message.put("alarmLevel", level);
        message.put("deviceTime", deviceTimeEpochSecond);
        realtimePublisher.publish(identity, "alarm", cmd, message);
    }

    private boolean saveAlarm(WeisensingDeviceRegistry.DeviceIdentity identity, String alarmType, int level,
                              Map<String, Object> detail, long deviceTimeEpochSecond) {
        String cooldownKey = identity.deviceId() + ":" + alarmType;
        long now = clock.millis();
        Long last = alarmCooldown.get(cooldownKey);
        if (last != null && now - last < alarmCooldownSeconds * 1000L) {
            return false; // 冷却期内同类型告警去重（在床 5s/包防刷，见字段注释）
        }
        alarmCooldown.put(cooldownKey, now);
        WeisensingAlarmRecordDO alarm = new WeisensingAlarmRecordDO();
        alarm.setDeviceId(identity.deviceId());
        alarm.setAlarmType(alarmType);
        alarm.setAlarmLevel(level);
        alarm.setDetail(JsonUtils.toJsonString(detail));
        alarm.setDeviceTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(deviceTimeEpochSecond),
                ZoneId.systemDefault()));
        alarm.setHandleStatus(WeisensingAlarmRecordDO.HANDLE_STATUS_NONE);
        alarmRecordMapper.insert(alarm);
        log.info("[维森告警] deviceId={} sc={} type={} level={} detail={}",
                identity.deviceId(), identity.scCode(), alarmType, level, alarm.getDetail());
        return true;
    }

    // ---------- 上下线通知 ----------

    private void notifyOnline(long sc, WeisensingDeviceRegistry.DeviceIdentity identity) {
        // 修复 C：与 OFFLINE 任务共用 SC 条纹锁，保证同设备「检查+发布」顺序一致
        synchronized (stateLock(sc)) {
            if (onlineNotified.add(sc)) {
                sendState(identity, IotDeviceStateEnum.ONLINE.getState());
                log.info("[维森设备上线] deviceId={} sc={}", identity.deviceId(), sc);
            }
        }
    }

    private Object stateLock(long sc) {
        return stateLocks[(int) Math.floorMod(sc, stateLocks.length)];
    }

    @Override
    public void onSessionClosed(long sc) {
        if (!onlineNotified.remove(sc)) {
            return; // 从未通知上线（宽限期/未识别连接），无需下线
        }
        try {
            executor.execute(() -> {
                try {
                    // 修复 C：与 notifyOnline 按 SC 条纹锁串行化，防 OFFLINE 晚于新连接 ONLINE 落库覆盖
                    synchronized (stateLock(sc)) {
                        // 修复 B：设备已重连（新会话活跃）→ 本次断开不构成下线，跳过 OFFLINE 与 0x6A 旁证
                        Channel current = sessionRegistry.channel(sc);
                        if (current != null && current.isActive()) {
                            log.info("[维森断开跳过下线] sc={} 新连接已活跃（重连/顶替竞态保护）", sc);
                            return;
                        }
                        WeisensingDeviceRegistry.Result result = deviceRegistry.resolve(sc);
                        if (result instanceof WeisensingDeviceRegistry.Result.Known known) {
                            // 0x6A 断连旁证：SENT 的改配命令无 0x10 应答时，断开视为改配成功（§5.5）
                            try {
                                commandService.markConnectionClosedAfterConfig(known.identity().deviceId());
                            } catch (Exception e) {
                                log.error("[维森0x6A断连旁证处理失败] sc={}", sc, e);
                            }
                            sendState(known.identity(), IotDeviceStateEnum.OFFLINE.getState());
                            log.info("[维森设备下线] deviceId={} sc={}（重连 10s 内自愈，Q7）",
                                    known.identity().deviceId(), sc);
                        }
                    }
                } catch (Exception e) {
                    log.error("[维森下线通知失败] sc={}", sc, e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // 拒绝处理器已计数；下线判定兜底：设备重连首帧会恢复 ONLINE，状态最终一致
        }
    }

    // ---------- 消息总线 / 应答 ----------

    private void postProperty(WeisensingDeviceRegistry.DeviceIdentity identity, Map<String, Object> properties) {
        deviceMessageProducer.sendDeviceMessage(IotDeviceMessage.requestOf(
                identity.deviceId(), identity.tenantId(), WeisensingProtocolConstants.SERVER_ID,
                IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod(), properties));
    }

    private void sendState(WeisensingDeviceRegistry.DeviceIdentity identity, Integer state) {
        deviceMessageProducer.sendDeviceMessage(IotDeviceMessage.requestOf(
                identity.deviceId(), identity.tenantId(), WeisensingProtocolConstants.SERVER_ID,
                IotDeviceMessageMethodEnum.STATE_UPDATE.getMethod(),
                new IotDeviceStateUpdateReqDTO(state)));
    }

    /** 被动应答（0x71/0x72/0x64/0x67；不走 command_log——那是人工下发命令的审计，§5.5）。 */
    private void reply(Channel channel, WeisensingFrame request, byte cmd, byte[] data) {
        if (!channel.isActive()) {
            log.debug("[维森应答丢弃] 设备已断开 cmd=0x{} sc={}", Integer.toHexString(cmd & 0xFF),
                    request.scCode());
            return;
        }
        WeisensingFrame response = new WeisensingFrame(request.scCode(),
                System.currentTimeMillis() / 1000, cmd, data);
        channel.writeAndFlush(response);
    }
}
