package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import static cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyConnectionService.invalid;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 本模块仓储+共享Redis+供应商HTTP；任务与通信时间按租户/设备/报告隔离。
 * 用户授权的超时恢复复用报告号、有锁和冷却，无新体征不重复恢复；配置guard.*为待迁移兼容项；双部署拓扑仍待独立验收。
 */
@Service
public class IotThirdPartyMonitoringService {
    @Resource private IotDeviceMapper devices;
    @Resource private IotProductMapper products;
    @Resource private IotThirdPartyConnectionService connections;
    @Resource private List<IotThirdPartyMonitoringClient> clients;
    @Resource private StringRedisTemplate redis;
    private java.time.Clock clock = java.time.Clock.systemUTC();
    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end", Long.class);

    public Map<String, String> status(Long id) {
        var device=validate(id);var task=read(device);task.putAll(communication(device,task));return task;
    }
    /** Read-only capability validation; never connects to the supplier. */
    public boolean supportsQuickCheck(Long id) {
        try {
            var device=validate(id);var product=products.selectById(device.getProductId());
            var config=connections.get(device.getThirdPartyConnectionId());
            if(!Objects.equals(product.getStatus(),1) || !Objects.equals(config.getStatus(),0)) return false;
            var client=clients.stream().filter(x->x.adapterType().equals(config.getAdapterType())).findFirst();
            if(client.isEmpty()) return false;
            client.get().validateConfiguration();return true;
        } catch(RuntimeException invalidConfiguration) { return false; }
    }
    public Map<String,String> communication(IotDeviceDO device) {
        if(device==null || !Objects.equals(device.getDeviceType(),3)) return Map.of();
        return communication(device,read(device));
    }
    private Map<String,String> communication(IotDeviceDO device,Map<String,String> task) {
        var last=new LinkedHashMap<String,String>();String json=redis.opsForValue().get(key(device)+":telemetry");
        if(json!=null) JsonUtils.parseTree(json).fields().forEachRemaining(x->last.put(x.getKey(),x.getValue().asText()));
        return IotThirdPartyCommunicationPolicy.evaluate(task,last,clock.millis());
    }
    /** 只记录校验/模板投影后的新体征采样，旧报告与重复采样不能刷新当前检测计时。 */
    public void recordTelemetry(IotDeviceDO device,String reportId,long sourceTimestamp) {
        if(!Objects.equals(device.getDeviceType(),3) || reportId==null || reportId.isBlank() || sourceTimestamp<=0) return;
        var task=read(device);
        if("monitoring".equals(task.get("status")) && !reportId.equals(task.get("reportId"))) return;
        String json=JsonUtils.toJsonString(Map.of("reportId",reportId,"sourceTimestamp",Long.toString(sourceTimestamp),"receivedAt",clock.instant().toString()));
        redis.execute(new DefaultRedisScript<>(
            "local v=redis.call('get',KEYS[1]); if v then local s=cjson.decode(v); if s.reportId==ARGV[1] and tonumber(s.sourceTimestamp)>=tonumber(ARGV[2]) then return 0 end end; redis.call('set',KEYS[1],ARGV[3]); return 1",Long.class),
            List.of(key(device)+":telemetry"),reportId,Long.toString(sourceTimestamp),json);
    }

    /** Shared by explicit POST and collector startup recovery; GET endpoints remain read-only. */
    public Map<String, String> ensureMonitoring(Long id) {
        return command(id, "start", true, null, () -> true);
    }
    /** Background entry: expected report and subscription ownership are rechecked under the command lock. */
    public Map<String,String> ensureMonitoring(Long id, String expectedReportId,
                                               java.util.function.BooleanSupplier authority) {
        return command(id,"start",true,Objects.requireNonNull(expectedReportId),Objects.requireNonNull(authority));
    }
    public Map<String, String> execute(Long id, String action) {
        return command(id, action, false, null, () -> true);
    }
    /** [IOT-DEPLOY] Guard reserves report in MySQL before IoT sends HTTP. Exact report
     * protects against stopping somebody else's admin/device task; never replace active report.
     */
    public Map<String,String> executeForReport(Long id,String action,String reportId) {
        if(reportId==null || !reportId.matches("[A-Za-z0-9_.:-]{1,31}")) throw invalid("报告号格式错误");
        return command(id,action,false,reportId,()->true);
    }
    /** [IOT-DEPLOY] Guard confirms a persisted valid report for the exact task. No HTTP,
     * no online-state update. Idempotent and cannot finish a different/admin report.
     */
    public Map<String,String> acknowledgeReport(Long id,String reportId) {
        var device=validate(id);
        String owner=UUID.randomUUID().toString(),lock=key(device)+":lock";
        if(!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,owner,Duration.ofSeconds(60)))) throw invalid("设备命令执行中，请稍后确认报告");
        try {
            var state=read(device);
            if(!reportId.equals(state.get("reportId"))) return Map.of("status","stale-report","reportId",reportId);
            state.put("status","completed");save(device,state);
            redis.opsForValue().set(key(device)+":completed",reportId);
            return state;
        } finally { redis.execute(UNLOCK,List.of(lock),owner); }
    }
    private Map<String, String> recoveryResult(IotDeviceDO device, Map<String,String> state, String action) {
        var result = new LinkedHashMap<>(state);
        result.putAll(communication(device, state));
        result.put("recoveryAction", action);
        return result;
    }
    private Map<String, String> command(Long id, String action, boolean recovery,
            String expectedReportId, java.util.function.BooleanSupplier authority) {
        if (!Set.of("start", "stop").contains(action)) throw invalid("未知监测操作");
        var device = validate(id);
        if (recovery) {
            var current = read(device);
            if (!authority.getAsBoolean() || (expectedReportId != null && !expectedReportId.equals(current.get("reportId"))))
                return recoveryResult(device,current,"stale-context");
            if (!"monitoring".equals(current.get("status"))
                    || !"timeout".equals(communication(device,current).get("communicationLevel")))
                return recoveryResult(device,current,"not-needed");
        }
        var product = products.selectById(device.getProductId());
        if (product == null || !Objects.equals(product.getDeviceType(), 3)
                || !Objects.equals(product.getThirdPartyConnectionId(), device.getThirdPartyConnectionId()))
            throw invalid("设备与三方产品连接不一致");
        var config = connections.get(device.getThirdPartyConnectionId());
        if (!IotThirdPartyConnectionService.devices(config.getDeviceIds()).contains(device.getExternalDeviceId()))
            throw invalid("设备不在三方连接允许范围内");
        if ("start".equals(action) && (product.getStatus() != 1 || config.getStatus() != 0)) {
            if (recovery) return recoveryResult(device,read(device),"disabled");
            throw invalid("开始监测前请发布产品并启用三方连接");
        }
        var client = clients.stream().filter(x -> x.adapterType().equals(config.getAdapterType())).findFirst()
                .orElseThrow(() -> invalid("该供应商尚不支持监测命令"));
        try { client.validateConfiguration(); }
        catch (RuntimeException e) { throw invalid(e.getMessage()); }
        String owner = UUID.randomUUID().toString(), lock = key(device) + ":lock";
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, owner, Duration.ofSeconds(60)))) {
            if (recovery) return recoveryResult(device,read(device),"busy");
            throw invalid("该设备命令正在执行，请稍后查看结果");
        }
        try {
            var state = read(device);
            String previous = state.get("status");
            if(!recovery && expectedReportId!=null) {
                if("stop".equals(action) && !expectedReportId.equals(state.get("reportId")))
                    throw invalid("当前监测报告号不一致，不能停止其他检测");
                if("start".equals(action) && expectedReportId.equals(state.get("reportId")))
                    return state; // Repeated transport delivery must not repeat a physical command.
            }
            var beforeCommand = new LinkedHashMap<>(state);
            if (recovery) {
                if (!authority.getAsBoolean() || (expectedReportId != null && !expectedReportId.equals(state.get("reportId"))))
                    return recoveryResult(device,state,"stale-context");
                // Queued work may outlive configuration, tenant/product relation or supplier identity.
                var fresh = validate(id);
                var freshProduct = products.selectById(fresh.getProductId());
                var freshConfig = connections.get(fresh.getThirdPartyConnectionId());
                if (!Objects.equals(fresh.getProductId(),device.getProductId())
                        || !Objects.equals(fresh.getTenantId(),device.getTenantId())
                        || !Objects.equals(fresh.getExternalDeviceId(),device.getExternalDeviceId())
                        || !Objects.equals(fresh.getThirdPartyConnectionId(),device.getThirdPartyConnectionId())
                        || !Objects.equals(freshConfig.getAdapterType(),config.getAdapterType()))
                    return recoveryResult(device,state,"stale-context");
                if (!Objects.equals(freshProduct.getStatus(),1) || !Objects.equals(freshConfig.getStatus(),0))
                    return recoveryResult(device,state,"disabled");
                var communication = communication(device,state);
                if (!"monitoring".equals(previous) || !"timeout".equals(communication.get("communicationLevel"))
                        || !state.containsKey("reportId"))
                    return recoveryResult(device,state,"not-needed");
                String attempted = state.get("recoveryAttemptedAt");
                if (attempted != null) {
                    long at = Instant.parse(attempted).toEpochMilli();
                    String last = communication.get("lastTelemetryAt");
                    if (last == null || Instant.parse(last).toEpochMilli() <= at)
                        return recoveryResult(device,state,"awaiting-data");
                    if (clock.millis() - at < Duration.ofMinutes(5).toMillis())
                        return recoveryResult(device,state,"cooldown");
                }
                // Persist before HTTP: crashes/timeouts must not allow another page/startup to repeat it.
                state.put("recoveryAttemptedAt", clock.instant().toString());
            }
            if (!recovery && "start".equals(action) && Set.of("monitoring", "starting", "unknown", "stopping").contains(previous))
                throw invalid("已有监测任务或结果待确认，请先停止当前任务，避免重复启动");
            if ("stop".equals(action) && !state.containsKey("reportId"))
                throw invalid("没有本平台发起的监测报告号，不能停止未知检测");
            if ("stop".equals(action) && Set.of("stopped", "completed").contains(previous)) return state;
            if (!recovery && "start".equals(action)) {
                state = new LinkedHashMap<>();
                state.put("reportId", expectedReportId != null ? expectedReportId : "G" + UUID.randomUUID().toString().replace("-", "").substring(0, 30));
            }
            state.put("status", "start".equals(action) ? "starting" : "stopping");
            save(device, state);
            try {
                if (recovery) {
                    var latestBeforeHttp = read(device);
                    if (!authority.getAsBoolean() || "completed".equals(latestBeforeHttp.get("status"))) {
                        // No HTTP was sent: don't consume the recovery budget or strand the task in starting.
                        if (!"completed".equals(latestBeforeHttp.get("status"))) save(device,beforeCommand);
                        return recoveryResult(device,read(device),"stale-context");
                    }
                }
                client.execute(action, device.getExternalDeviceId(), state.get("reportId"));
                var latest = read(device);
                state.put("status", "completed".equals(latest.get("status")) && state.get("reportId").equals(latest.get("reportId"))
                        ? "completed" : ("start".equals(action) ? "monitoring" : "stopped"));
                state.remove("error");
                if ("start".equals(action)) state.put("startedAt", clock.instant().toString());
                save(device, state);
                return recovery ? recoveryResult(device,read(device),"started") : state;
            } catch (Exception e) {
                // [IOT-DEPLOY] 2026-11-18 快检失败原因透传（user rule：点开始快检即调三方订阅，三方错误要报给
                // 小程序）：仅透传本层/供应商客户端包装的语义消息（不含地址、密钥，IOT-08）；原生网络异常只报
                // 类别防止泄漏对端地址。UNKNOWN 语义不变：报告号已保留、不自动重试 start，需先 stop（IOT-14）。
                String reason = e instanceof IllegalStateException || e instanceof IllegalArgumentException
                        ? String.valueOf(e.getMessage())
                        : "供应商网络异常(" + e.getClass().getSimpleName() + ")";
                state.put("status", "unknown");
                state.put("error", "命令结果待确认，请勿重复开始；可使用同一报告号停止监测");
                state.put("supplierError", reason);
                save(device, state);
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                throw invalid("供应商命令未确认成功(" + reason + ")。报告号已保留，请先停止本轮监测再重试。");
            }
        } finally { redis.execute(UNLOCK, List.of(lock), owner); }
    }

    /** Topic/白名单已由采集器校验；只接受当前设备、当前报告的完成通知。 */
    public void onCompleted(Long productId, String external, byte[] payload) {
        var event = JsonUtils.parseTree(new String(payload, java.nio.charset.StandardCharsets.UTF_8));
        if (!"COMPLETE_NOTICE".equals(event.path("msgType").asText()) || !external.equals(event.path("deviceId").asText())
                || !event.path("timestamp").isIntegralNumber() || event.path("timestamp").asLong() <= 0) return;
        var d = devices.selectOne(IotDeviceDO::getProductId, productId, IotDeviceDO::getDeviceName, external);
        if (d == null || !Objects.equals(d.getDeviceType(), 3)) return;
        redis.execute(new DefaultRedisScript<>(
                "local v=redis.call('get',KEYS[1]); if not v then return 0 end; local s=cjson.decode(v); "
                + "if s.reportId~=ARGV[1] then return 0 end; s.status='completed'; s.updatedAt=ARGV[2]; "
                + "redis.call('set',KEYS[1],cjson.encode(s)); redis.call('set',KEYS[2],ARGV[1]); return 1", Long.class),
                List.of(key(d), key(d) + ":completed"), event.path("reportId").asText(), Instant.now().toString());
    }

    private IotDeviceDO validate(Long id) {
        var d = devices.selectById(id);
        if (d == null) throw invalid("设备不存在");
        if (!Objects.equals(d.getDeviceType(), 3)) throw invalid("仅三方设备支持监测命令");
        var p = products.selectById(d.getProductId());
        if (p == null || !Objects.equals(p.getDeviceType(), 3) || p.getThirdPartyConnectionId() == null)
            throw invalid("三方产品尚未绑定来源连接");
        if (d.getThirdPartyConnectionId() != null && !d.getThirdPartyConnectionId().equals(p.getThirdPartyConnectionId()))
            throw invalid("设备来源与产品连接不一致");
        var config = connections.get(p.getThirdPartyConnectionId());
        // 手动创建的三方设备可能尚未收到首条消息；仅在白名单精确匹配时使用设备名称作为供应商编号。
        String external = d.getExternalDeviceId() == null || d.getExternalDeviceId().isBlank()
                ? d.getDeviceName() : d.getExternalDeviceId();
        if (!IotThirdPartyConnectionService.devices(config.getDeviceIds()).contains(external))
            throw invalid("设备编号不在三方连接允许范围内，请核对设备名称与供应商编号");
        d.setThirdPartyConnectionId(p.getThirdPartyConnectionId());
        d.setExternalDeviceId(external);
        return d;
    }
    private String key(IotDeviceDO d) { return "iot:third-party:monitor:" + d.getTenantId() + ":" + d.getId(); }
    private Map<String, String> read(IotDeviceDO d) {
        String value = redis.opsForValue().get(key(d));
        var result = new LinkedHashMap<String, String>();
        if (value != null) JsonUtils.parseTree(value).fields().forEachRemaining(x -> result.put(x.getKey(), x.getValue().asText()));
        if (result.containsKey("reportId") && result.get("reportId").equals(redis.opsForValue().get(key(d) + ":completed")))
            result.put("status", "completed");
        result.putIfAbsent("status", "idle");
        return result;
    }
    private void save(IotDeviceDO d, Map<String, String> state) {
        state.put("updatedAt", clock.instant().toString());
        // 不设自动过期，避免过期后丢失仍在进行的检测报告号。Redis 需持久化及备份。
        redis.opsForValue().set(key(d), JsonUtils.toJsonString(state));
    }
}
