package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.hutool.core.util.HexUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingCommandPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingCommandLogDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingCommandLogMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingOtaSessionMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_COMMAND_IN_PROGRESS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_OTA_IN_PROGRESS;

/**
 * 维森下行命令编排（§5.5）：幂等门禁 → OTA 互斥门禁（§6.5）→ command_log 审计 → 编码下发 →
 * 应答匹配 ACKED → 超时分级重试。
 *
 * <p>协议应答帧无请求 ID，仅支持单发单答：按 (deviceId, command) 匹配最近一条 SENT。
 * 0x6A 改配的断连旁证（先断后答）由 {@link #markConnectionClosedAfterConfig} 落 ACKED +
 * {@code connection-closed-after-config} 备注，长期生效确认靠 0x02 心跳回显（device_info.server_address）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingSessionRegistry（发送）、WeisensingCommandLogMapper / WeisensingOtaSessionMapper / IotDeviceMapper
 * config: yudao.iot.weisensing.command-timeout-seconds
 * idempotency: dispatch 幂等门禁（同设备同命令 PENDING/SENT 拒绝）
 * failure: 设备离线置 FAILED；超时按分级重试或 TIMEOUT；OTA 互斥抛业务异常
 * verification: WeisensingCommandServiceTest（全假依赖 + EmbeddedChannel 语义由 SessionRegistry mock 承担）
 */
@Slf4j
@Service
public class WeisensingCommandService {

    /** 命令展示名（command_log.command_name）。 */
    private static final Map<Integer, String> COMMAND_NAMES = Map.ofEntries(
            Map.entry(0x61, "获取设备信息"), Map.entry(0x62, "获取设备状态"), Map.entry(0x63, "清除呼叫"),
            Map.entry(0x64, "时间同步"), Map.entry(0x65, "清除SOS"), Map.entry(0x67, "体征确认"),
            Map.entry(0x6A, "配置目的地"), Map.entry(0x6B, "配置WiFi"), Map.entry(0x6C, "获取在离床"),
            Map.entry(0x71, "心跳确认"), Map.entry(0x72, "在离床确认"), Map.entry(0x75, "远程重启"),
            Map.entry(0x7C, "设置IP模式"));

    /**
     * 分级重试（§5.5）：查询类 1 次（幂等）；确认类 0（周期自愈）；配置类 1（幂等 + 回显兜底）；
     * 0x75 重启 0（0x08 已答但超时误判会造成二次重启）。
     */
    private static final Map<Integer, Integer> RETRY_POLICY = Map.ofEntries(
            Map.entry(0x61, 1), Map.entry(0x62, 1), Map.entry(0x64, 1), Map.entry(0x6C, 1),   // 查询类
            Map.entry(0x63, 1), Map.entry(0x65, 1),                                           // 清除类（幂等）
            Map.entry(0x6A, 1), Map.entry(0x6B, 1), Map.entry(0x7C, 1),                       // 配置类
            Map.entry(0x67, 0), Map.entry(0x71, 0), Map.entry(0x72, 0),                       // 确认类
            Map.entry(0x75, 0));                                                               // 重启（不自动重试）

    /** 应答帧 → 源命令（§5.5-5：0x01/0x02 既是周期上报也是 0x61/0x62 的应答）。 */
    private static final Map<Integer, Integer> ACK_SOURCE = Map.of(
            0x08, 0x75, 0x10, 0x6A, 0x11, 0x6B, 0x18, 0x7C, 0x01, 0x61, 0x02, 0x62);

    /** OTA 互斥的破坏性命令（§6.5：下发会中断升级或使设备失联）。 */
    private static final Set<Integer> OTA_MUTEX_COMMANDS = Set.of(0x75, 0x6A, 0x6B, 0x7C);

    @Resource
    private WeisensingCommandLogMapper commandLogMapper;
    @Resource
    private WeisensingOtaSessionMapper otaSessionMapper;
    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private WeisensingSessionRegistry sessionRegistry;

    /** SENT 无应答判定超时（秒）。 */
    @Value("${yudao.iot.weisensing.command-timeout-seconds:30}")
    private int commandTimeoutSeconds = 30;

    // ========== 下发编排 ==========

    // ---------- m1-9：Admin 查询（轮询命令结果，§8.2） ----------

    public PageResult<WeisensingCommandLogDO> getCommandPage(WeisensingCommandPageReqVO reqVO) {
        return commandLogMapper.selectPage(reqVO);
    }

    public WeisensingCommandLogDO getCommand(Long id) {
        return commandLogMapper.selectById(id);
    }

    /**
     * 下发一条命令（幂等门禁 → OTA 互斥 → PENDING → 在线编码下发 SENT / 离线 FAILED）。
     *
     * @return command_log 主键
     */
    public Long dispatch(Long deviceId, int cmd, byte[] payload) {
        // 设备主档：Admin API（带租户）与系统线程（无租户）统一 ignore 直查
        IotDeviceDO device = TenantUtils.executeIgnore(() -> deviceMapper.selectById(deviceId));
        if (device == null || StrUtil.isBlank(device.getExternalDeviceId())) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        long sc = parseSc(device.getExternalDeviceId());
        try {
            return TenantUtils.execute(device.getTenantId(), () -> doDispatch(deviceId, sc, cmd, payload));
        } catch (RuntimeException e) {
            // TenantUtils.execute(Callable) 统一包 RuntimeException（框架行为）：还原 ServiceException
            // 给全局异常处理器，否则 Admin API 的门禁拦截会以 500 而非业务错误码返回前端
            if (e.getCause() instanceof ServiceException cause) {
                throw cause;
            }
            throw e;
        }
    }

    private Long doDispatch(Long deviceId, long sc, int cmd, byte[] payload) {
        // 1. 幂等门禁：同设备同命令 PENDING/SENT 未完结 → 拒绝
        if (commandLogMapper.selectUnfinished(deviceId, cmd) != null) {
            throw exception(WEISENSING_COMMAND_IN_PROGRESS);
        }
        // 2. OTA 互斥门禁（§6.5）：升级中拒绝破坏性命令
        if (OTA_MUTEX_COMMANDS.contains(cmd) && otaSessionMapper.selectInProgressByDeviceId(deviceId) != null) {
            throw exception(WEISENSING_OTA_IN_PROGRESS);
        }
        // 3. command_log PENDING → 发送
        WeisensingCommandLogDO record = new WeisensingCommandLogDO();
        record.setDeviceId(deviceId);
        record.setCommand(cmd);
        record.setCommandName(COMMAND_NAMES.getOrDefault(cmd, "0x" + Integer.toHexString(cmd)));
        record.setPayloadHex(payload == null ? "" : HexUtil.encodeHexStr(payload));
        record.setStatus(WeisensingCommandLogDO.STATUS_PENDING);
        record.setRetryCount(0);
        commandLogMapper.insert(record);

        WeisensingFrame frame = new WeisensingFrame(sc, System.currentTimeMillis() / 1000, cmd,
                payload == null ? new byte[0] : payload);
        boolean sent = sessionRegistry.send(sc, frame);
        WeisensingCommandLogDO update = new WeisensingCommandLogDO();
        update.setId(record.getId());
        if (sent) {
            update.setStatus(WeisensingCommandLogDO.STATUS_SENT);
        } else {
            update.setStatus(WeisensingCommandLogDO.STATUS_FAILED);
            update.setError("设备离线");
        }
        commandLogMapper.updateById(update);
        log.info("[维森命令下发] deviceId={} sc={} cmd=0x{}({}) result={}",
                deviceId, sc, Integer.toHexString(cmd), record.getCommandName(),
                sent ? "SENT" : "FAILED(设备离线)");
        return record.getId();
    }

    // ========== 应答匹配（dispatcher 上行帧触发） ==========

    /** 应答帧到达：按 (deviceId, 源命令) 匹配最近 SENT → ACKED（无 SENT 时静默——周期上报常态）。 */
    public void markAcked(Long deviceId, int ackCmd, byte[] ackPayload) {
        Integer source = ACK_SOURCE.get(ackCmd);
        if (source == null) {
            return;
        }
        TenantUtils.executeIgnore(() -> {
            WeisensingCommandLogDO sent = commandLogMapper.selectLatestSent(deviceId, source);
            if (sent == null) {
                return; // 0x01/0x02 周期上报为主，无待答命令时静默
            }
            markAckedInternal(sent.getId(),
                    ackPayload == null ? "" : HexUtil.encodeHexStr(ackPayload), null);
            log.info("[维森命令应答] deviceId={} commandLog={} ackCmd=0x{} source=0x{}",
                    deviceId, sent.getId(), Integer.toHexString(ackCmd), Integer.toHexString(source));
        });
    }

    // ---------- 0x6A 断连旁证（§5.5，连接断开触发） ----------

    /**
     * 0x6A 改配后设备先断后答（收不到 0x10）：连接断开本身视为改配成功的旁证 → ACKED。
     * 长期生效确认由 0x02 心跳回显（device_info.server_address 与目标比对）承担。
     */
    public void markConnectionClosedAfterConfig(Long deviceId) {
        TenantUtils.executeIgnore(() -> {
            WeisensingCommandLogDO sent = commandLogMapper.selectLatestSent(deviceId,
                    0x6A);
            if (sent == null) {
                return;
            }
            markAckedInternal(sent.getId(), null, WeisensingCommandLogDO.ERROR_CONNECTION_CLOSED_AFTER_CONFIG);
            log.info("[维森0x6A断连旁证] deviceId={} commandLog={} 视为改配成功（设备将重连新服务器，§5.5）",
                    deviceId, sent.getId());
        });
    }

    private void markAckedInternal(Long id, String ackPayloadHex, String errorNote) {
        WeisensingCommandLogDO update = new WeisensingCommandLogDO();
        update.setId(id);
        update.setStatus(WeisensingCommandLogDO.STATUS_ACKED);
        update.setAckPayloadHex(ackPayloadHex);
        update.setAckTime(LocalDateTime.now());
        if (errorNote != null) {
            update.setError(errorNote);
        }
        commandLogMapper.updateById(update);
    }

    // ========== 超时扫描（调度器每 5s 触发） ==========

    /** 扫描超时 SENT：未超时跳过；有重试额度且重发成功 → retryCount+1（新一轮等待）；否则 TIMEOUT。 */
    public void scanTimeouts() {
        List<WeisensingCommandLogDO> sents = TenantUtils.executeIgnore(
                () -> commandLogMapper.selectListByStatus(WeisensingCommandLogDO.STATUS_SENT));
        if (sents == null || sents.isEmpty()) {
            return;
        }
        LocalDateTime deadline = LocalDateTime.now().minusSeconds(commandTimeoutSeconds);
        for (WeisensingCommandLogDO sent : sents) {
            // 超时基准 update_time：下发/重试时间（重试后自动刷新，开启新一轮等待）
            if (sent.getUpdateTime() == null || sent.getUpdateTime().isAfter(deadline)) {
                continue;
            }
            try {
                // [IOT-DEPLOY] 调度线程（weisensing-cmd-scan）无租户上下文：写租户表须与 markAcked/
                // markConnectionClosedAfterConfig 同模式走 executeIgnore，否则 TenantLineInnerInterceptor
                // 拼 UPDATE 租户条件时 getRequiredTenantId() 抛「不存在租户编号」
                TenantUtils.executeIgnore(() -> handleTimeout(sent));
            } catch (Exception e) {
                log.error("[维森命令超时处理失败] commandLog={} cmd={}", sent.getId(), sent.getCommand(), e);
            }
        }
    }

    private void handleTimeout(WeisensingCommandLogDO sent) {
        int cmd = sent.getCommand();
        int usedRetry = sent.getRetryCount() == null ? 0 : sent.getRetryCount();
        int maxRetry = RETRY_POLICY.getOrDefault(cmd, 0);
        if (usedRetry < maxRetry && retrySend(sent)) {
            WeisensingCommandLogDO update = new WeisensingCommandLogDO();
            update.setId(sent.getId());
            update.setRetryCount(usedRetry + 1);
            commandLogMapper.updateById(update); // 保持 SENT，update_time 刷新开启新一轮等待
            log.info("[维森命令重试] commandLog={} cmd=0x{} retry {}/{}（分级策略 §5.5）",
                    sent.getId(), Integer.toHexString(cmd), usedRetry + 1, maxRetry);
            return;
        }
        WeisensingCommandLogDO update = new WeisensingCommandLogDO();
        update.setId(sent.getId());
        update.setStatus(WeisensingCommandLogDO.STATUS_TIMEOUT);
        commandLogMapper.updateById(update);
        log.warn("[维森命令超时] commandLog={} deviceId={} cmd=0x{} retry {}/{}（无应答）",
                sent.getId(), sent.getDeviceId(), Integer.toHexString(cmd), usedRetry, maxRetry);
    }

    private boolean retrySend(WeisensingCommandLogDO sent) {
        IotDeviceDO device = TenantUtils.executeIgnore(() -> deviceMapper.selectById(sent.getDeviceId()));
        if (device == null || StrUtil.isBlank(device.getExternalDeviceId())) {
            return false; // 设备已删除：不浪费重试额度，直接 TIMEOUT
        }
        long sc = parseSc(device.getExternalDeviceId());
        byte[] payload = StrUtil.isBlank(sent.getPayloadHex())
                ? new byte[0] : HexUtil.decodeHex(sent.getPayloadHex());
        WeisensingFrame frame = new WeisensingFrame(sc, System.currentTimeMillis() / 1000,
                sent.getCommand(), payload);
        return sessionRegistry.send(sc, frame); // 离线 false：不计数，直接走 TIMEOUT
    }

    // ========== 语义化命令入口（Admin API 调用，m1-9） ==========

    /** 0x75 远程重启（设备回 0x08 后重启；不自动重试）。 */
    public Long reboot(Long deviceId) {
        return dispatch(deviceId, 0x75, new byte[0]);
    }

    /**
     * 0x6A 配置目的地服务器（改地址核心；设备应用后自断重连新服务器，Q6）。
     * DATA：{@code 地址\0 ; PORT(2B 大端)}（与 0x02 心跳回显结构对称，联调核对）。
     */
    public Long setServerAddress(Long deviceId, String host, int port) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(host.getBytes(StandardCharsets.US_ASCII));
        out.write(0x00);
        out.write(';');
        out.write(port >> 8);
        out.write(port & 0xFF);
        return dispatch(deviceId, 0x6A, out.toByteArray());
    }

    /** 0x6B 配置 WiFi。DATA：{@code SSID\0 ; 密码\0}（联调核对）。 */
    public Long setWifi(Long deviceId, String ssid, String password) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ssid.getBytes(StandardCharsets.US_ASCII));
        out.write(0x00);
        out.write(';');
        out.writeBytes(password.getBytes(StandardCharsets.US_ASCII));
        out.write(0x00);
        return dispatch(deviceId, 0x6B, out.toByteArray());
    }

    /** 0x64 时间同步（14B ASCII，与 0x03 应答同构）。 */
    public Long timeSync(Long deviceId) {
        return dispatch(deviceId, 0x64, WeisensingPayloadParsers.formatTimeSyncData());
    }

    /** 0x63 清除呼叫。 */
    public Long clearCall(Long deviceId) {
        return dispatch(deviceId, 0x63, new byte[0]);
    }

    /** 0x65 清除 SOS。 */
    public Long clearSos(Long deviceId) {
        return dispatch(deviceId, 0x65, new byte[0]);
    }

    /** 0x61 获取设备基本信息（设备回 0x01）。 */
    public Long queryDeviceInfo(Long deviceId) {
        return dispatch(deviceId, 0x61, new byte[0]);
    }

    /** 0x62 获取设备状态（设备回 0x02）。 */
    public Long queryDeviceState(Long deviceId) {
        return dispatch(deviceId, 0x62, new byte[0]);
    }

    /** 0x6C 获取在离床（设备回 0x07）。 */
    public Long queryBedState(Long deviceId) {
        return dispatch(deviceId, 0x6C, new byte[0]);
    }

    /** 0x7C 设置 IP 模式（0 DHCP / 1 静态）。 */
    public Long setIpMode(Long deviceId, int mode) {
        return dispatch(deviceId, 0x7C, new byte[]{(byte) mode});
    }

    // ---------- 辅助 ----------

    private static long parseSc(String externalDeviceId) {
        try {
            return Long.parseLong(externalDeviceId.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("维森设备 external_device_id 非数字 SC: " + externalDeviceId);
        }
    }
}
