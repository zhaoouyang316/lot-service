package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandPageReqVO;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanCommandLogDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan.IotYunfanCommandLogMapper;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_COMMAND_IN_PROGRESS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_COMMAND_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_COMMAND_PARAM_INVALID;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_IMEI_INVALID;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_OFFLINE;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_PRODUCT_TYPE_INVALID;

/**
 * 云帆 FDV6-W 下行命令编排（03 §3/§5/§6/§7/§9）：get/set 提交 → 每设备串行锁 → command_log PENDING →
 * Redis 队列 → 采集器 owner drain 发布 SENT → opt 响应关联 SUCCESS/FAIL → 超时 sweep TIMEOUT（不盲重试）。
 *
 * <p>镜像 {@code WeisensingCommandService} 的「门禁 → 审计 → 下发 → 应答匹配 → 超时」骨架，但云帆为 MQTT：
 * 维森 TCP 连接在进程内可同步 send；云帆共享 EMQX 连接仅在采集器 owner 实例，Admin 可在任意实例提交，
 * 故下发经 Redis 队列跨进程交接（IOT-11），由 owner 在 tick 内 {@link #drainQueue} 发布（IOT-13 单一执行权）。
 * 通过 {@link DownlinkPublisher} 回调接收发布能力，CommandService 不反向依赖 Collector（避免循环 bean 依赖）。
 *
 * <p>FDV6-W 报文无 requestId：每设备串行锁 iot:yunfan:cmd:lock:{imei}（锁值=命令id）保证同一 IMEI 同一时刻
 * 仅一条在途命令；响应靠 imei + opt（=commandType）关联最近一条在途（{@code selectUnfinishedByImei}）。
 * set 有副作用，超时不自动重试（IOT-14）；超时/失败/响应终态均精确释放锁（RELEASE 脚本校验锁值）。
 *
 * <p>状态外置（IOT-12）：command_log 表为持久事实，Redis 锁/队列为协调信号；队列丢失（Redis 重启）时
 * {@link #scanTimeouts} 按 DB PENDING 重新入队恢复，不丢命令、不从内存队列认定事实。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotYunfanCommandLogMapper / IotDeviceMapper / IotProductMapper（本模块仓储）、
 *               StringRedisTemplate（锁/队列）、YunfanProperties（超时/topic 配置）；
 *               发布能力经 DownlinkPublisher 回调由 YunfanCollector 提供（不反向依赖）；跨模块仅 API（IOT-02）
 * config: yudao.iot.yunfan.command.*（timeout/lock-buffer/drain-batch/pending-grace）、mqtt.*-topic-template
 * state: 命令状态外置 command_log + Redis 锁/队列（IOT-12），不依赖单进程内存
 * idempotency: 每设备串行锁 + DB 在途门禁；publishPending 仅处理 PENDING（重复 drain 幂等）
 * failure: 设备离线门禁 DEVICE_OFFLINE；发布失败 FAIL；超时 TIMEOUT 不盲重试（IOT-14）；锁 TTL 兜底
 * verification: YunfanCommandServiceTest（提交/门禁/校验/发布/响应关联/超时/串行锁）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Service
public class YunfanCommandService {

    /** 命令队列（Redis List，跨进程交接信号；owner 采集器 tick drain，IOT-11/13）. */
    static final String QUEUE_KEY = "iot:yunfan:cmd:queue";
    /** 每设备串行锁前缀（锁值=命令id，终态精确释放）. */
    static final String LOCK_PREFIX = "iot:yunfan:cmd:lock:";

    /** 释放锁：仅当锁值==本命令id 才删（防误删他人锁，镜像 Collector RELEASE）. */
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",
            Long.class);

    /** 可写属性值域（模板 accessMode=rw 单一事实源，IOT-18：不硬编码范围，随模板演进）. */
    private static final Map<String, RwSpec> RW_SPECS = buildRwSpecs();
    /** 可读属性键（get 校验：模板全部 identifiers）. */
    private static final Set<String> READABLE = IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.identifiers();

    @Resource
    private IotYunfanCommandLogMapper commandLogMapper;
    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private IotProductMapper productMapper;
    @Resource
    private StringRedisTemplate redis;
    @Resource
    private YunfanProperties properties;

    /**
     * 下行发布回调（由采集器 owner 用共享 MQTT 连接实现，CommandService 不反向依赖 Collector）.
     */
    @FunctionalInterface
    public interface DownlinkPublisher {
        /**
         * 发布下行报文到设备 set/get topic.
         *
         * @return 是否发布成功（连接可用）；false → 命令置 FAIL 并释放锁
         */
        boolean publish(String imei, String commandType, String payloadJson);
    }

    /** 可写属性值域规范（double: min/max；enum: 允许值集）. */
    private record RwSpec(String dataType, double min, double max, Set<Integer> allowed) {
    }

    // ========== Admin 提交入口（03 §9.1，返回命令主键供前端轮询） ==========

    /** 设置设备属性（下行 set；params 键须为模板 rw 属性，值须在值域内）. */
    public Long setProperties(Long deviceId, Map<String, Object> params) {
        return dispatch(deviceId, IotYunfanCommandLogDO.TYPE_SET, params, null);
    }

    /** 读取设备属性（下行 get；keys 须为模板可读属性）. */
    public Long getProperties(Long deviceId, List<String> keys) {
        return dispatch(deviceId, IotYunfanCommandLogDO.TYPE_GET, null, keys);
    }

    /** 获得命令日志（轮询命令结果）. */
    public IotYunfanCommandLogDO getCommand(Long id) {
        IotYunfanCommandLogDO cmd = commandLogMapper.selectById(id);
        if (cmd == null) {
            throw exception(YUNFAN_COMMAND_NOT_EXISTS);
        }
        return cmd;
    }

    /** 命令日志分页（设备维护页命令日志区块，05 §1.4）. */
    public PageResult<IotYunfanCommandLogDO> getCommandPage(YunfanCommandPageReqVO reqVO) {
        return commandLogMapper.selectPage(reqVO);
    }

    // ========== 下发编排（门禁 → 审计 PENDING → 串行锁 → 入队） ==========

    private Long dispatch(Long deviceId, String type, Map<String, Object> params, List<String> keys) {
        // 设备主档：Admin API（带租户）与系统线程（无租户）统一 ignore 直查（镜像维森 dispatch）
        IotDeviceDO device = TenantUtils.executeIgnore(() -> deviceMapper.selectById(deviceId));
        if (device == null || StrUtil.isBlank(device.getExternalDeviceId())) {
            throw exception(YUNFAN_DEVICE_NOT_EXISTS);
        }
        String imei = device.getExternalDeviceId().trim();
        if (!imei.matches("[A-Za-z0-9_.:-]{1,128}")) {
            throw exception(YUNFAN_DEVICE_IMEI_INVALID);
        }
        try {
            return TenantUtils.execute(device.getTenantId(), () -> doDispatch(device, imei, type, params, keys));
        } catch (RuntimeException e) {
            // TenantUtils.execute(Callable) 统一包 RuntimeException（框架行为）：还原 ServiceException，
            // 否则 Admin API 门禁拦截会以 500 而非业务错误码返回前端（镜像维森 dispatch）
            if (e.getCause() instanceof ServiceException cause) {
                throw cause;
            }
            throw e;
        }
    }

    private Long doDispatch(IotDeviceDO device, String imei, String type,
                            Map<String, Object> params, List<String> keys) {
        // 1. 产品云帆校验（IOT-18：deviceType=0 直连 + protocolType=yunfan，防混入维森/标准直连）
        IotProductDO product = productMapper.selectById(device.getProductId());
        if (product == null
                || !Objects.equals(device.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                || !YunfanThingModelSyncService.PROTOCOL_TYPE.equals(product.getProtocolType())) {
            throw exception(YUNFAN_PRODUCT_TYPE_INVALID);
        }
        // 2. 离线门禁：仅 OFFLINE 拦截；INACTIVE 乐观尝试（可能在线未上报），不可达则超时（IOT-14 不伪造）
        if (IotDeviceStateEnum.OFFLINE.getState().equals(device.getState())) {
            throw exception(YUNFAN_DEVICE_OFFLINE);
        }
        // 3. 参数校验 + 报文构建（模板值域单一事实源；FDV6-W 下行值均为字符串）
        String payload;
        String requestKeys;
        if (IotYunfanCommandLogDO.TYPE_SET.equals(type)) {
            validateSet(params);
            requestKeys = JsonUtils.toJsonString(new ArrayList<>(params.keySet()));
            Map<String, Object> sp = new LinkedHashMap<>();
            params.forEach((k, v) -> sp.put(k, String.valueOf(v)));
            payload = buildPayload("set", sp);
        } else {
            validateGet(keys);
            requestKeys = JsonUtils.toJsonString(keys);
            Map<String, Object> gp = new LinkedHashMap<>();
            // 【待协议核对 IOT-17】get params 键占位结构（值空串），联调以厂商协议 V1.3 为准
            keys.forEach(k -> gp.put(k, ""));
            payload = buildPayload("get", gp);
        }
        // 4. 幂等门禁：同 IMEI 在途命令（PENDING/SENT）未完结 → 拒绝（DB 事实，跨节点一致）
        if (commandLogMapper.selectUnfinishedByImei(imei) != null) {
            throw exception(YUNFAN_COMMAND_IN_PROGRESS);
        }
        // 5. command_log PENDING 落库（审计 + 持久事实，IOT-12）
        IotYunfanCommandLogDO record = IotYunfanCommandLogDO.builder()
                .deviceId(device.getId()).imei(imei).commandType(type)
                .requestKeys(requestKeys).payload(payload)
                .status(IotYunfanCommandLogDO.STATUS_PENDING).build();
        record.setTenantId(device.getTenantId());
        commandLogMapper.insert(record);
        Long id = record.getId();
        // 6. 每设备串行锁（SETNX 跨节点原子门禁；锁值=命令id 供终态精确释放；TTL 覆盖整个 SENT 等待期）
        int lockTtl = properties.getCommand().getTimeoutSeconds() + properties.getCommand().getLockBufferSeconds();
        Boolean locked = redis.opsForValue().setIfAbsent(LOCK_PREFIX + imei, String.valueOf(id), Duration.ofSeconds(lockTtl));
        if (!Boolean.TRUE.equals(locked)) {
            // 竞态：另一命令已持锁 → 本条置 FAIL 审计 + 抛在途（不释放他人锁）
            IotYunfanCommandLogDO fail = new IotYunfanCommandLogDO();
            fail.setId(id);
            fail.setStatus(IotYunfanCommandLogDO.STATUS_FAIL);
            fail.setErrorMsg("设备有命令执行中");
            commandLogMapper.updateById(fail);
            throw exception(YUNFAN_COMMAND_IN_PROGRESS);
        }
        // 7. 入队（Redis 跨进程信号，owner 采集器 tick drain 发布，IOT-11/13）
        redis.opsForList().rightPush(QUEUE_KEY, String.valueOf(id));
        log.info("[云帆命令提交] deviceId={} imei={} type={} commandLog={} keys={}",
                device.getId(), imei, type, id, requestKeys);
        return id;
    }

    // ========== owner 采集器 tick 调用：队列 drain 发布 ==========

    /**
     * drain 命令队列并发布（仅 owner 采集器 tick 调用，IOT-13）。LPOP 命令id → 加载 PENDING → 发布 SENT/FAIL。
     * publishPending 仅处理 PENDING（重复/已处理 id 幂等跳过）；队列丢失的 PENDING 由 {@link #scanTimeouts} 恢复。
     */
    public void drainQueue(DownlinkPublisher publisher) {
        TenantUtils.executeIgnore(() -> {
            for (int i = 0; i < properties.getCommand().getDrainBatch(); i++) {
                String idStr = redis.opsForList().leftPop(QUEUE_KEY);
                if (idStr == null) {
                    break;
                }
                Long id = parseId(idStr);
                if (id == null) {
                    continue;
                }
                IotYunfanCommandLogDO cmd = commandLogMapper.selectById(id);
                if (cmd != null && IotYunfanCommandLogDO.STATUS_PENDING.equals(cmd.getStatus())) {
                    publishPending(cmd, publisher);
                }
            }
        });
    }

    private void publishPending(IotYunfanCommandLogDO cmd, DownlinkPublisher publisher) {
        boolean ok;
        try {
            ok = publisher.publish(cmd.getImei(), cmd.getCommandType(), cmd.getPayload());
        } catch (Exception e) {
            log.warn("[云帆下行发布异常] commandLog={} imei={} type={}",
                    cmd.getId(), cmd.getImei(), e.getClass().getSimpleName());
            ok = false;
        }
        IotYunfanCommandLogDO update = new IotYunfanCommandLogDO();
        update.setId(cmd.getId());
        LocalDateTime now = LocalDateTime.now();
        if (ok) {
            update.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
            update.setSentAt(now);
            update.setTimeoutAt(now.plusSeconds(properties.getCommand().getTimeoutSeconds()));
            log.info("[云帆命令发布] commandLog={} imei={} type={} → SENT", cmd.getId(), cmd.getImei(), cmd.getCommandType());
        } else {
            update.setStatus(IotYunfanCommandLogDO.STATUS_FAIL);
            update.setErrorMsg("下行发布失败（连接不可用或设备离线）");
            releaseLock(cmd.getImei(), cmd.getId());
            log.warn("[云帆命令发布失败] commandLog={} imei={} → FAIL", cmd.getId(), cmd.getImei());
        }
        commandLogMapper.updateById(update);
    }

    // ========== opt 响应关联（采集器 receive 路由触发） ==========

    /**
     * get/set 响应到达：按 imei 反查最近一条在途命令，opt 须匹配 commandType → SUCCESS/FAIL + 释放锁。
     * 无在途命令（周期/重复/迟到响应）静默；类型不匹配仅 WARN 不误改（每设备串行锁保证唯一在途）。
     */
    public void markResponse(String imei, String opt, String res, String paramsJson) {
        TenantUtils.executeIgnore(() -> {
            IotYunfanCommandLogDO cmd = commandLogMapper.selectUnfinishedByImei(imei);
            if (cmd == null) {
                return;
            }
            if (!Objects.equals(cmd.getCommandType(), opt)) {
                log.warn("[云帆命令响应类型不匹配] imei={} commandLog={} expect={} got={}",
                        imei, cmd.getId(), cmd.getCommandType(), opt);
                return;
            }
            boolean success = "success".equals(res);
            IotYunfanCommandLogDO update = new IotYunfanCommandLogDO();
            update.setId(cmd.getId());
            update.setStatus(success ? IotYunfanCommandLogDO.STATUS_SUCCESS : IotYunfanCommandLogDO.STATUS_FAIL);
            update.setRespondedAt(LocalDateTime.now());
            update.setResponse(truncate(paramsJson, 2048));
            if (!success) {
                update.setErrorMsg("设备响应 res=fail");
            }
            commandLogMapper.updateById(update);
            releaseLock(imei, cmd.getId());
            log.info("[云帆命令响应] imei={} commandLog={} opt={} res={} → {}",
                    imei, cmd.getId(), opt, res, update.getStatus());
        });
    }

    // ========== 超时扫描（owner 采集器每 commandScanSeconds 触发） ==========

    /**
     * 扫描超时：SENT 过 timeoutAt → TIMEOUT（不盲重试，IOT-14）；PENDING 兜底——从未发布超 timeout → TIMEOUT，
     * 超 pendingGrace 未发布 → 重新入队恢复（Redis 队列丢失/owner 曾宕机，DB 为持久事实 IOT-12）。全租户 ignore。
     */
    public void scanTimeouts() {
        TenantUtils.executeIgnore(() -> {
            LocalDateTime now = LocalDateTime.now();
            int timeout = properties.getCommand().getTimeoutSeconds();
            int grace = properties.getCommand().getPendingGraceSeconds();
            for (IotYunfanCommandLogDO cmd : commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_SENT)) {
                if (cmd.getTimeoutAt() != null && cmd.getTimeoutAt().isBefore(now)) {
                    markTerminal(cmd, IotYunfanCommandLogDO.STATUS_TIMEOUT, "命令超时未收到响应（不自动重试）");
                }
            }
            for (IotYunfanCommandLogDO cmd : commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_PENDING)) {
                LocalDateTime created = cmd.getCreateTime();
                if (created == null) {
                    continue;
                }
                if (created.plusSeconds(timeout).isBefore(now)) {
                    markTerminal(cmd, IotYunfanCommandLogDO.STATUS_TIMEOUT, "命令长时间未发布（队列丢失或采集器不可用）");
                } else if (created.plusSeconds(grace).isBefore(now)) {
                    redis.opsForList().rightPush(QUEUE_KEY, String.valueOf(cmd.getId()));
                    log.info("[云帆命令重新入队] commandLog={} imei={}（PENDING 超 {}s 未发布，恢复）",
                            cmd.getId(), cmd.getImei(), grace);
                }
            }
        });
    }

    private void markTerminal(IotYunfanCommandLogDO cmd, String status, String errorMsg) {
        IotYunfanCommandLogDO update = new IotYunfanCommandLogDO();
        update.setId(cmd.getId());
        update.setStatus(status);
        update.setErrorMsg(errorMsg);
        commandLogMapper.updateById(update);
        releaseLock(cmd.getImei(), cmd.getId());
        log.warn("[云帆命令终态] commandLog={} imei={} status={} reason={}", cmd.getId(), cmd.getImei(), status, errorMsg);
    }

    private void releaseLock(String imei, Long id) {
        try {
            redis.execute(RELEASE, List.of(LOCK_PREFIX + imei), String.valueOf(id));
        } catch (Exception ignored) {
            // 释放失败由锁 TTL 兜底（timeout+buffer 后自动过期）
        }
    }

    // ========== 参数校验 + 报文构建（模板值域单一事实源，IOT-18） ==========

    private void validateSet(Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            throw exception(YUNFAN_COMMAND_PARAM_INVALID);
        }
        for (Map.Entry<String, Object> e : params.entrySet()) {
            RwSpec spec = RW_SPECS.get(e.getKey());
            if (spec == null || e.getValue() == null) {
                throw exception(YUNFAN_COMMAND_PARAM_INVALID); // 非可写属性 / 空值
            }
            String raw = String.valueOf(e.getValue()).trim();
            if ("double".equals(spec.dataType())) {
                double v;
                try {
                    v = Double.parseDouble(raw);
                } catch (NumberFormatException ex) {
                    throw exception(YUNFAN_COMMAND_PARAM_INVALID);
                }
                if (v < spec.min() || v > spec.max()) {
                    throw exception(YUNFAN_COMMAND_PARAM_INVALID);
                }
            } else {
                int v;
                try {
                    v = Integer.parseInt(raw);
                } catch (NumberFormatException ex) {
                    throw exception(YUNFAN_COMMAND_PARAM_INVALID);
                }
                if (!spec.allowed().contains(v)) {
                    throw exception(YUNFAN_COMMAND_PARAM_INVALID);
                }
            }
        }
    }

    private void validateGet(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            throw exception(YUNFAN_COMMAND_PARAM_INVALID);
        }
        for (String k : keys) {
            if (k == null || !READABLE.contains(k)) {
                throw exception(YUNFAN_COMMAND_PARAM_INVALID);
            }
        }
    }

    private static String buildPayload(String method, Map<String, Object> params) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version", "1.0");
        payload.put("method", method);
        payload.put("params", params);
        return JsonUtils.toJsonString(payload);
    }

    /** 从模板 definitions 提取 accessMode=rw 属性值域（double: dataSpecs.min/max；enum: dataSpecsList[].value）. */
    @SuppressWarnings("unchecked")
    private static Map<String, RwSpec> buildRwSpecs() {
        Map<String, RwSpec> specs = new LinkedHashMap<>();
        for (Map<String, Object> def : IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.definitions()) {
            Map<String, Object> prop = (Map<String, Object>) def.get("property");
            if (prop == null || !"rw".equals(prop.get("accessMode"))) {
                continue;
            }
            String id = (String) def.get("identifier");
            String dataType = (String) prop.get("dataType");
            if ("double".equals(dataType)) {
                Map<String, Object> ds = (Map<String, Object>) prop.get("dataSpecs");
                double min = Double.parseDouble(String.valueOf(ds.get("min")));
                double max = Double.parseDouble(String.valueOf(ds.get("max")));
                specs.put(id, new RwSpec(dataType, min, max, null));
            } else if ("enum".equals(dataType)) {
                List<Map<String, Object>> list = (List<Map<String, Object>>) prop.get("dataSpecsList");
                Set<Integer> allowed = new LinkedHashSet<>();
                for (Map<String, Object> item : list) {
                    allowed.add((Integer) item.get("value"));
                }
                specs.put(id, new RwSpec(dataType, 0, 0, allowed));
            }
        }
        return Map.copyOf(specs);
    }

    // ---------- 辅助 ----------

    private static Long parseId(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}