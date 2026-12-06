package cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaStartRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingOtaSessionMapper;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_FIRMWARE_NOT_ENABLED;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_OTA_IN_PROGRESS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_OTA_SESSION_FINISHED;

/**
 * 维森 OTA 升级会话状态机（§6.3）：
 * PENDING → ANNOUNCED → TRANSFERRING → COMPLETE → VERIFIED（或 CANCELLED/FAILED 终态）。
 *
 * <p>触发路径：Admin API 发起（在线直发 0x66 / 离线登记 PENDING）；设备 0x0B 询问（仅 WiFi，§6.1）；
 * 0x0A 逐包应答（服务器按包号无状态直答，天然断点续传）；0x01/0x02 版本观测闭环 VERIFIED（§6.6）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingOtaSessionMapper / WeisensingFirmwareMapper / IotDeviceMapper（主档）、
 *               WeisensingFirmwareCache（切片）、WeisensingSessionRegistry（0x66 定向下发）
 * config: yudao.iot.weisensing.ota-max-concurrent / ota-session-timeout-minutes / ota-pending-timeout-hours
 * idempotency: 发起前查未终结会话（OTA_IN_PROGRESS 拒绝）；0x0A 重复包 retry_count 观测
 * failure: 0x0A 校验失败静默丢包（协议无 NACK，§6.4）；超时扫描统一置 FAILED（含 TRANSFERRING
 *          断流——设计 §6.3 未给该态超时，实现补充 24h 兜底，防止互斥门禁 §6.5 被挂死会话锁死）
 * verification: WeisensingOtaSessionServiceTest（全假依赖状态机语义）
 */
@Slf4j
@Service
public class WeisensingOtaSessionService {

    @Resource
    private WeisensingOtaSessionMapper otaSessionMapper;
    @Resource
    private WeisensingFirmwareMapper firmwareMapper;
    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private WeisensingFirmwareCache firmwareCache;
    @Resource
    private WeisensingSessionRegistry sessionRegistry;

    /** 同时 TRANSFERRING 的会话数上限（超限时 0x0B 触发任务保持 PENDING 延迟启动，§6.3）。 */
    @Value("${yudao.iot.weisensing.ota-max-concurrent:50}")
    private int otaMaxConcurrent = 50;
    /** ANNOUNCED 无 0x0A 进展 / COMPLETE 等版本上报的超时（分钟，§6.3/§6.6）。 */
    @Value("${yudao.iot.weisensing.ota-session-timeout-minutes:30}")
    private int otaSessionTimeoutMinutes = 30;
    /** PENDING 等设备上线的超时（小时，§6.3）；TRANSFERRING 断流兜底复用（见类注释 failure）。 */
    @Value("${yudao.iot.weisensing.ota-pending-timeout-hours:24}")
    private int otaPendingTimeoutHours = 24;

    // ========== 发起（Admin API，m1-9 挂接） ==========

    /**
     * 批量发起（§8.5）：逐台独立成败（部分失败不阻断其它：每台独立 PENDING 会话，无跨设备事务语义）。
     */
    public List<WeisensingOtaStartRespVO> startBatch(List<Long> deviceIds, Long firmwareId) {
        return deviceIds.stream().map(deviceId -> {
            WeisensingOtaStartRespVO row = new WeisensingOtaStartRespVO();
            row.setDeviceId(deviceId);
            try {
                row.setSessionId(startSession(deviceId, firmwareId));
                row.setSuccess(true);
            } catch (ServiceException e) {
                row.setSuccess(false);
                row.setErrorMessage(e.getMessage());
            }
            return row;
        }).toList();
    }

    /** Admin 会话分页（状态过滤，进度=currentPack/totalPack，§8.5）。 */
    public PageResult<WeisensingOtaSessionDO> getOtaSessionPage(WeisensingOtaPageReqVO reqVO) {
        return otaSessionMapper.selectPage(reqVO);
    }

    /** 会话详情（不存在返回 null，与通用 get 语义一致）。 */
    public WeisensingOtaSessionDO getOtaSession(Long id) {
        return otaSessionMapper.selectById(id);
    }

    /**
     * 单设备发起升级：固件校验 → 互斥校验 → PENDING 落库 → 在线直发 0x66（ANNOUNCED）/ 离线保持 PENDING。
     *
     * @return 会话主键（批量发起由 m1-9 controller 循环调用，部分失败语义由其决定）
     */
    public Long startSession(Long deviceId, Long firmwareId) {
        WeisensingFirmwareDO firmware = firmwareMapper.selectById(firmwareId);
        if (firmware == null || !WeisensingFirmwareDO.STATUS_ENABLED.equals(firmware.getStatus())) {
            throw exception(WEISENSING_FIRMWARE_NOT_ENABLED);
        }
        IotDeviceDO device = deviceMapper.selectById(deviceId);
        if (device == null || StrUtil.isBlank(device.getExternalDeviceId())) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        // 互斥：PENDING/ANNOUNCED/TRANSFERRING/COMPLETE 任一未终结会话存在即拒绝
        if (otaSessionMapper.selectLatestByDeviceIdAndStatuses(deviceId,
                WeisensingOtaSessionDO.STATUS_PENDING,
                WeisensingOtaSessionDO.STATUS_ANNOUNCED,
                WeisensingOtaSessionDO.STATUS_TRANSFERRING,
                WeisensingOtaSessionDO.STATUS_COMPLETE) != null) {
            throw exception(WEISENSING_OTA_IN_PROGRESS);
        }

        WeisensingOtaSessionDO session = WeisensingOtaSessionDO.builder()
                .deviceId(deviceId)
                .firmwareId(firmwareId)
                .triggerMode(WeisensingOtaSessionDO.TRIGGER_MANUAL)
                .status(WeisensingOtaSessionDO.STATUS_PENDING)
                // -1 = 尚未应答任何包（包号从 0 起；SQL DEFAULT 0 仅影响手动插入行，首包会被误计 retry，无碍）
                .currentPack(-1)
                .totalPack(firmware.getPackNum())
                .retryCount(0)
                .build();
        otaSessionMapper.insert(session);

        long sc = parseSc(device.getExternalDeviceId());
        boolean announced = announceIfOnline(session, sc);
        log.info("[维森OTA发起] deviceId={} sc={} firmwareId={}({}) packNum={} 初始状态={}",
                deviceId, sc, firmwareId, firmware.getVersionText(), session.getTotalPack(),
                announced ? "ANNOUNCED(在线直发)" : "PENDING(离线等待)");
        return session.getId();
    }

    /** 设备在线（含 0x0B 询问）时直发 0x66 → ANNOUNCED；离线保持 PENDING。 */
    private boolean announceIfOnline(WeisensingOtaSessionDO session, long sc) {
        if (sessionRegistry.channel(sc) == null) {
            return false; // 离线：PENDING（等 0x0B 询问或超时 FAILED）
        }
        return announce(session, sc);
    }

    // ========== 0x0B 主动请求升级（dispatcher 租户上下文内调用） ==========

    /**
     * §6.1：有 PENDING 会话且网络状态=00(WiFi) → 回 0x66 转 ANNOUNCED；
     * 4G(01) 忽略（文档 V2.0：仅 WiFi 支持 OTA）；无任务静默丢弃（文档明确「不做任何处理」）。
     */
    public void handleAnnounceRequest(WeisensingDeviceRegistry.DeviceIdentity identity, byte[] data) {
        Integer networkType = WeisensingPayloadParsers.parseOtaUpgradeRequest(data);
        if (networkType == null) {
            log.debug("[维森0x0B空载荷忽略] deviceId={}", identity.deviceId());
            return;
        }
        if (networkType != 0) {
            log.info("[维森0x0B非WiFi忽略] deviceId={} networkType={}（仅 WiFi 支持 OTA，§6.1）",
                    identity.deviceId(), networkType);
            return;
        }
        WeisensingOtaSessionDO session = otaSessionMapper.selectLatestByDeviceIdAndStatuses(
                identity.deviceId(), WeisensingOtaSessionDO.STATUS_PENDING);
        if (session == null) {
            log.debug("[维森0x0B无任务静默丢弃] deviceId={}（文档明确不做任何处理）", identity.deviceId());
            return;
        }
        // 并发限流（§6.3）：超限时保持 PENDING 延迟启动
        Long transferring = otaSessionMapper.countByStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING);
        if (transferring != null && transferring >= otaMaxConcurrent) {
            log.warn("[维森0x0B限流保持PENDING] deviceId={} concurrent={} >= {}",
                    identity.deviceId(), transferring, otaMaxConcurrent);
            return;
        }
        announce(session, Long.parseLong(identity.scCode()));
    }

    // ========== 0x0A 请求固件包（dispatcher 租户上下文内调用） ==========

    /**
     * §6.4 校验链：会话 ∈ {ANNOUNCED, TRANSFERRING}（终态后静默丢弃）→ 包号合法 → 切片 →
     * 更新进度（首个 0x0A 转 TRANSFERRING；最后包应答置 COMPLETE，设备即将重启）。
     *
     * @return 0x68 的 DATA（包号 4B 大端 + 切片数据）；任何校验失败返回 null（调用方不回错误帧）
     */
    public byte[] handlePacketRequest(WeisensingDeviceRegistry.DeviceIdentity identity, WeisensingFrame frame) {
        Integer packId = WeisensingPayloadParsers.parseOtaPackRequest(frame.data());
        if (packId == null) {
            log.warn("[维森0x0A载荷不足静默丢弃] deviceId={} dataLen={}",
                    identity.deviceId(), frame.data().length);
            return null;
        }
        WeisensingOtaSessionDO session = otaSessionMapper.selectLatestByDeviceIdAndStatuses(
                identity.deviceId(),
                WeisensingOtaSessionDO.STATUS_ANNOUNCED,
                WeisensingOtaSessionDO.STATUS_TRANSFERRING);
        if (session == null) {
            // COMPLETE/终态后到达的 0x0A 静默丢弃（§6.4）；无会话常态也走这里
            log.debug("[维森0x0A无进行中会话静默丢弃] deviceId={} packId={}", identity.deviceId(), packId);
            return null;
        }
        if (packId >= session.getTotalPack()) {
            log.warn("[维森0x0A包号越界静默丢弃] deviceId={} packId={} totalPack={}",
                    identity.deviceId(), packId, session.getTotalPack());
            return null;
        }
        WeisensingFirmwareDO firmware = firmwareMapper.selectById(session.getFirmwareId());
        if (firmware == null) {
            log.error("[维森0x0A固件记录缺失] deviceId={} firmwareId={}",
                    identity.deviceId(), session.getFirmwareId());
            return null;
        }
        byte[] slice = firmwareCache.slice(firmware, packId);
        if (slice == null) {
            return null; // 切片失败已记日志（协议无 NACK，静默丢弃）
        }

        // 进度更新：首 0x0A 转 TRANSFERRING；重复包 retry_count 观测；最后包置 COMPLETE（§6.1）
        WeisensingOtaSessionDO update = new WeisensingOtaSessionDO();
        update.setId(session.getId());
        if (WeisensingOtaSessionDO.STATUS_ANNOUNCED.equals(session.getStatus())) {
            update.setStatus(WeisensingOtaSessionDO.STATUS_TRANSFERRING);
        }
        if (packId == session.getTotalPack() - 1) {
            update.setStatus(WeisensingOtaSessionDO.STATUS_COMPLETE);
            log.info("[维森OTA最后包应答] deviceId={} session={} packId={}（设备即将重启，§6.1）",
                    identity.deviceId(), session.getId(), packId);
        }
        if (packId > session.getCurrentPack()) {
            update.setCurrentPack(packId);
        } else {
            update.setRetryCount(session.getRetryCount() == null ? 1 : session.getRetryCount() + 1);
        }
        otaSessionMapper.updateById(update);

        // 0x68 DATA：包号 4B 大端 + 切片（≤ pack_size，LEN 上限 4096 已覆盖，§4.5）
        return ByteBuffer.allocate(4 + slice.length)
                .putInt(packId)
                .put(slice)
                .array();
    }

    /** 发 0x66（PackNum 4B 大端）：发送成功 → ANNOUNCED + startTime；失败保持 PENDING。 */
    private boolean announce(WeisensingOtaSessionDO session, long sc) {
        byte[] payload = ByteBuffer.allocate(4).putInt(session.getTotalPack()).array();
        WeisensingFrame frame = new WeisensingFrame(sc, System.currentTimeMillis() / 1000,
                WeisensingProtocolConstants.CMD_OTA_START & 0xFF, payload);
        boolean sent = sessionRegistry.send(sc, frame);
        if (sent) {
            WeisensingOtaSessionDO update = new WeisensingOtaSessionDO();
            update.setId(session.getId());
            update.setStatus(WeisensingOtaSessionDO.STATUS_ANNOUNCED);
            update.setStartTime(LocalDateTime.now());
            otaSessionMapper.updateById(update);
            log.info("[维森0x66已下发] deviceId={} sc={} session={} packNum={}",
                    session.getDeviceId(), sc, session.getId(), session.getTotalPack());
        } else {
            log.info("[维森0x66下发失败保持PENDING] deviceId={} sc={} session={}（设备已离线）",
                    session.getDeviceId(), sc, session.getId());
        }
        return sent;
    }

    // ========== 升级结果验证（dispatcher 0x01/0x02 钩子，§6.6） ==========

    /** COMPLETE 会话 + 上报 appVersion 与固件 versionRaw 比对：相等 VERIFIED；不等 FAILED（注明观测值）。 */
    public void markVersionObserved(Long deviceId, Integer appVersion) {
        if (appVersion == null) {
            return;
        }
        WeisensingOtaSessionDO session = otaSessionMapper.selectLatestByDeviceIdAndStatuses(
                deviceId, WeisensingOtaSessionDO.STATUS_COMPLETE);
        if (session == null) {
            return;
        }
        WeisensingFirmwareDO firmware = firmwareMapper.selectById(session.getFirmwareId());
        if (firmware == null) {
            return;
        }
        WeisensingOtaSessionDO update = new WeisensingOtaSessionDO();
        update.setId(session.getId());
        update.setFinishTime(LocalDateTime.now());
        if (appVersion.equals(firmware.getVersionRaw())) {
            update.setStatus(WeisensingOtaSessionDO.STATUS_VERIFIED);
            log.info("[维森OTA升级确认] deviceId={} session={} appVersion={}（升级闭环，§6.6）",
                    deviceId, session.getId(), appVersion);
        } else {
            update.setStatus(WeisensingOtaSessionDO.STATUS_FAILED);
            update.setError("observed-version: " + appVersion + ", expected: " + firmware.getVersionRaw());
            log.warn("[维森OTA版本不匹配] deviceId={} session={} observed={} expected={}",
                    deviceId, session.getId(), appVersion, firmware.getVersionRaw());
        }
        otaSessionMapper.updateById(update);
    }

    // ========== 取消（Admin API，m1-9 挂接） ==========

    /**
     * §6.3 取消语义：PENDING/ANNOUNCED/TRANSFERRING → CANCELLED（后续 0x0A 按终态静默丢弃，
     * 设备侧行为依赖 §12-Q18，可能自重试至放弃）；终态会话拒绝。
     */
    public void cancel(Long sessionId) {
        WeisensingOtaSessionDO session = otaSessionMapper.selectById(sessionId);
        if (session == null || isTerminal(session.getStatus())) {
            throw exception(WEISENSING_OTA_SESSION_FINISHED);
        }
        WeisensingOtaSessionDO update = new WeisensingOtaSessionDO();
        update.setId(sessionId);
        update.setStatus(WeisensingOtaSessionDO.STATUS_CANCELLED);
        update.setFinishTime(LocalDateTime.now());
        otaSessionMapper.updateById(update);
        log.info("[维森OTA取消] session={} deviceId={} from={}",
                sessionId, session.getDeviceId(), session.getStatus());
    }

    private static boolean isTerminal(String status) {
        return WeisensingOtaSessionDO.STATUS_VERIFIED.equals(status)
                || WeisensingOtaSessionDO.STATUS_FAILED.equals(status)
                || WeisensingOtaSessionDO.STATUS_CANCELLED.equals(status);
    }

    // ========== 超时扫描（调度器线程无租户上下文，§6.3） ==========

    /** PENDING 24h 未上线 / ANNOUNCED 30min 无 0x0A / TRANSFERRING 24h 无进展 / COMPLETE 30min 无版本上报 → FAILED。 */
    public void scanTimeouts() {
        LocalDateTime now = LocalDateTime.now();
        failIfStale(WeisensingOtaSessionDO.STATUS_PENDING,
                now.minusHours(otaPendingTimeoutHours), "pending-timeout：等待设备上线超时");
        failIfStale(WeisensingOtaSessionDO.STATUS_ANNOUNCED,
                now.minusMinutes(otaSessionTimeoutMinutes), "announced-timeout：无 0x0A 请求超时");
        failIfStale(WeisensingOtaSessionDO.STATUS_TRANSFERRING,
                now.minusHours(otaPendingTimeoutHours), "transferring-stalled：传输无进展超时（互斥门禁防死锁兜底）");
        failIfStale(WeisensingOtaSessionDO.STATUS_COMPLETE,
                now.minusMinutes(otaSessionTimeoutMinutes), "version-confirm-timeout：未观测到新版本（§6.6）");
    }

    /** 超时基准：PENDING 用 create_time（无任何更新），其余用 update_time（最近活动/状态变更）。 */
    private void failIfStale(String status, LocalDateTime deadline, String reason) {
        List<WeisensingOtaSessionDO> sessions = TenantUtils.executeIgnore(
                () -> otaSessionMapper.selectListByStatus(status));
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WeisensingOtaSessionDO session : sessions) {
            LocalDateTime base = WeisensingOtaSessionDO.STATUS_PENDING.equals(status)
                    ? session.getCreateTime() : session.getUpdateTime();
            if (base == null || base.isAfter(deadline)) {
                continue;
            }
            WeisensingOtaSessionDO update = new WeisensingOtaSessionDO();
            update.setId(session.getId());
            update.setStatus(WeisensingOtaSessionDO.STATUS_FAILED);
            update.setFinishTime(LocalDateTime.now());
            update.setError(reason);
            TenantUtils.executeIgnore(() -> otaSessionMapper.updateById(update));
            log.warn("[维森OTA会话超时失败] session={} deviceId={} status={} reason={}",
                    session.getId(), session.getDeviceId(), status, reason);
        }
    }

    /** SC 主档值（external_device_id，4B 小端无符号十进制字符串）→ long。 */
    private static long parseSc(String externalDeviceId) {
        return Long.parseLong(externalDeviceId.trim());
    }
}
