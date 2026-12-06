package cn.iocoder.yudao.module.guard.service.voip;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceRepository;
import cn.iocoder.yudao.module.im.api.ImGuardDeviceApi;
import cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import jakarta.annotation.Resource;
import java.sql.Timestamp;
import java.util.*;

/**
 * 微信硬件 VOIP 业务服务（guard 域；不碰 IM 模块、不用 MP 模块）。
 *
 * <p>[IOT-DEPLOY]
 * owner: guard-server
 * modes: integrated, standalone（表/接口行为一致；配置 guard.voip.* 各自文件同步）
 * dependencies: GuardVoipRepository（guard 库）、GuardDeviceService.HubContext（X-Hub-Id 解析复用）、
 *   GuardVoipWeChatClient（wecooper/小程序服务端两个外部 HTTP）
 * config: guard.voip.enabled（默认 false）
 * state: 全在 guard_voip_* 三表；无进程内状态
 * idempotency: 通话事件按状态机谓词幂等；授权/注册 upsert；重复呼叫进行中返回 BUSY 原通话
 * failure: wecooper/微信失败显式抛错；绑定缺失 403；通话不存在 404
 * verification: 编译通过；接口/状态机/双模式验收待用户重启后执行（U1–U8）
 */
@Service
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
public class GuardVoipService {
    private static final Logger log = LoggerFactory.getLogger(GuardVoipService.class);
    public static final int DIRECTION_MEMBER = 1; // 家属 → 中控
    public static final int DIRECTION_DEVICE = 2; // 中控 → 家属

    @Resource private GuardVoipRepository repo;
    @Resource private GuardVoipWeChatClient wechat;
    @Resource private GuardVoipProperties props;
    @Resource private GuardDeviceRepository deviceRepo;
    @Resource private IotGuardDeviceApi iot;
    @Resource private ImGuardDeviceApi imGuard;
    @Resource private Environment environment;
    private String iotKey() {
        String k = environment.getProperty("guard.device.iot-service-key", "");
        return k.length() >= 32 ? k : null;
    }
    private String imKey() {
        String k = environment.getProperty("guard.device.im-service-key", "");
        return k.length() >= 32 ? k : null;
    }

    private void requireEnabled() {
        if (!props.isEnabled()) throw new ServiceException(503, "语音通话功能未开启");
    }

    // ==================== 预检与授权（家属端） ====================

    /**
     * 呼叫预检三查 + BUSY：①开关 ②绑定（hubMembers：守护对象 owner ∪ 启用授权成员）
     * ③设备注册状态；授权未知不拦截（微信侧权威，本地镜像缺失时以实际弹窗兜底 —— 03 流程图 §3）。
     */
    public Map<String, Object> precheck(long tenant, long member, long hub) {
        requireEnabled();
        String reason = null;
        if (!bound(tenant, member, hub)) reason = "NOT_BOUND";
        else if (repo.device(tenant, hub) == null || ((Number) repo.device(tenant, hub).get("register_status")).intValue() != 1) {
            reason = "DEVICE_NOT_REGISTERED";
        } else {
            var active = repo.activeCall(tenant, member, hub);
            if (active != null) reason = "BUSY";
        }
        if (reason == null) {
            var auth = repo.auth(tenant, member, hub);
            boolean known = auth != null && ((Number) auth.get("auth_status")).intValue() == 1;
            return Map.of("canCall", true, "needAuth", !known);
        }
        return Map.of("canCall", false, "reason", reason);
    }

    /** 小程序授权回调自报（微信为权威；本表镜像供预检/后台展示）。 */
    public void saveAuth(long tenant, long member, long hub, boolean authorized) {
        requireEnabled();
        if (!bound(tenant, member, hub)) throw new ServiceException(403, "与该设备无绑定关系");
        repo.saveAuth(tenant, member, hub, authorized);
    }

    // ==================== 通话（双端） ====================

    /** 家属主叫上报（direction=1）：绑定 + BUSY 校验后落呼叫中一行，返回 callId。 */
    public Map<String, Object> memberCall(long tenant, long member, long hub, int mediaType) {
        requireEnabled();
        if (!bound(tenant, member, hub)) throw new ServiceException(403, "与该设备无绑定关系");
        var active = repo.activeCall(tenant, member, hub);
        if (active != null) throw new ServiceException(409, "对方忙（通话进行中）");
        return Map.of("callId", repo.createCall(tenant, member, hub, DIRECTION_MEMBER, mediaType));
    }

    /** 设备主叫上报（direction=2，X-Hub-Id）：校验 member 在该 hub 的绑定集合内。 */
    public Map<String, Object> hubCall(GuardDeviceService.HubContext ctx, long member, int mediaType) {
        requireEnabled();
        if (!bound(ctx.tenant(), member, ctx.hub())) throw new ServiceException(403, "该会员与设备无绑定关系");
        var active = repo.activeCall(ctx.tenant(), member, ctx.hub());
        if (active != null) throw new ServiceException(409, "对方忙（通话进行中）");
        return Map.of("callId", repo.createCall(ctx.tenant(), member, ctx.hub(), DIRECTION_DEVICE, mediaType));
    }

    /** 家属端事件上报：通话必须属于该 member；ANSWERED/HANGUP/REJECTED/CANCELLED。 */
    public Map<String, Object> memberEvent(long tenant, long member, String callId, String event) {
        requireEnabled();
        var call = ownCall(tenant, member, callId);
        repo.touchMemberReport(tenant, callId);
        return view(repo.applyEvent(tenant, callId, event));
    }

    /** 设备端事件上报（X-Hub-Id）：通话的 hub 必须与请求设备一致。 */
    public Map<String, Object> hubEvent(GuardDeviceService.HubContext ctx, String callId, String event) {
        requireEnabled();
        var call = repo.call(ctx.tenant(), callId);
        if (call == null) throw new ServiceException(404, "通话不存在");
        if (((Number) call.get("hub_device_id")).longValue() != ctx.hub()) throw new ServiceException(403, "通话不属于该设备");
        repo.touchDeviceReport(ctx.tenant(), callId);
        return view(repo.applyEvent(ctx.tenant(), callId, event));
    }

    private Map<String, Object> ownCall(long tenant, long member, String callId) {
        var call = repo.call(tenant, callId);
        if (call == null) throw new ServiceException(404, "通话不存在");
        if (((Number) call.get("member_id")).longValue() != member) throw new ServiceException(403, "通话不属于当前用户");
        return call;
    }

    /** 绑定判定：hubMembers（守护对象 owner ∪ 启用授权成员，与家书好友同一集合）。 */
    private boolean bound(long tenant, long member, long hub) {
        return deviceRepo.hubMembers(tenant, hub).stream()
                .anyMatch(row -> row.get("memberId") != null && ((Number) row.get("memberId")).longValue() == member);
    }

    // ==================== 设备侧（X-Hub-Id） ====================

    /**
     * 设备端 device-info：注册状态 + sn/modelId + snTicket（WMPF 设备验证用）。
     * 未建档时懒注册（幂等 addDevice）；失败仍返回状态（last_error），让设备端可见原因。
     */
    public Map<String, Object> hubDeviceInfo(GuardDeviceService.HubContext ctx) {
        requireEnabled();
        Map<String, Object> row = repo.device(ctx.tenant(), ctx.hub());
        if (row == null) {
            repo.upsertDevice(ctx.tenant(), ctx.hub(), ctx.deviceName(), props.getWecooper().getModelId());
            register(ctx);
            row = repo.device(ctx.tenant(), ctx.hub());
        } else if (((Number) row.get("register_status")).intValue() == 0) {
            register(ctx);
            row = repo.device(ctx.tenant(), ctx.hub());
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("hubDeviceId", String.valueOf(ctx.hub()));
        view.put("sn", row.get("sn"));
        view.put("modelId", row.get("model_id"));
        view.put("registerStatus", ((Number) row.get("register_status")).intValue());
        view.put("lastError", row.get("last_error"));
        if (((Number) row.get("register_status")).intValue() == 1) {
            try {
                view.put("snTicket", wechat.snTicket((String) row.get("sn"), (String) row.get("model_id")));
            } catch (Exception e) {
                log.warn("[hubDeviceInfo][hub({}) snTicket 获取失败，返回注册态不含票据]", ctx.deviceName(), e);
            }
        }
        return view;
    }

    /** 调 wecooper addDevice 并落结果（建档懒注册 / 后台重试共用；失败抛错但状态已落库）。 */
    public void register(GuardDeviceService.HubContext ctx) {
        Map<String, Object> row = repo.device(ctx.tenant(), ctx.hub());
        if (row == null) repo.upsertDevice(ctx.tenant(), ctx.hub(), ctx.deviceName(), props.getWecooper().getModelId());
        try {
            wechat.addDevice(ctx.deviceName());
            repo.registerSuccess(ctx.tenant(), ctx.hub());
        } catch (ServiceException e) {
            repo.registerFail(ctx.tenant(), ctx.hub(), e.getMessage());
            throw e;
        }
    }

    // ==================== 查询（App + Admin） ====================

    /** 家属通话记录分页（自己的）。 */
    public Map<String, Object> memberCalls(long tenant, long member, int page, int size, Integer status) {
        var list = new ArrayList<Map<String, Object>>();
        for (var row : repo.callPage(tenant, member, page, size, status)) list.add(view(row));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", repo.callCount(tenant, member, status));
        return result;
    }
    /**
     * 我绑定中控的 VOIP 状态（注册 + 授权 + 影子 peerId），呼叫入口展示用。
     * peerId 供小程序把会话卡片（conversations device 行）/ frame 私聊页精确映射到 hub ——
     * iot hubIdentityById 反解 deviceName + im deviceMember 查影子会员，两条既有契约；
     * IM/IoT 凭据未配置或查询失败时 peerId=null 静默降级（与 hubImOverview 同语义）。
     */
    public List<Map<String, Object>> memberDevices(long tenant, long member) {
        var list = new ArrayList<Map<String, Object>>();
        for (var subject : repo.memberHubs(tenant, member)) {
            Object hub = subject.get("hub_device_id");
            if (hub == null) continue;
            long hubId = ((Number) hub).longValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("hubDeviceId", String.valueOf(hubId));
            row.put("subjectId", subject.get("subject_id"));
            row.put("name", subject.get("name"));
            var device = repo.device(tenant, hubId);
            row.put("registered", device != null && ((Number) device.get("register_status")).intValue() == 1);
            row.put("sn", device == null ? null : device.get("sn"));
            var auth = repo.auth(tenant, member, hubId);
            row.put("authorized", auth != null && ((Number) auth.get("auth_status")).intValue() == 1);
            row.put("peerId", shadowPeerIdQuietly(tenant, hubId));
            list.add(row);
        }
        return list;
    }
    /** hub → 影子会员 peerId（iot 反解 deviceName + im deviceMember）；失败/未配置返回 null。 */
    private String shadowPeerIdQuietly(long tenant, long hubId) {
        String iotKey = iotKey(), imKey = imKey();
        if (iotKey == null || imKey == null) return null;
        try {
            var identity = iot.hubIdentityById(iotKey, hubId, tenant).getCheckedData();
            if (identity == null || identity.deviceName() == null) return null;
            var shadow = imGuard.deviceMember(imKey, tenant,
                    new ImGuardDeviceApi.DeviceMemberQuery(identity.deviceName())).getCheckedData();
            return shadow == null ? null : String.valueOf(shadow.memberId());
        } catch (Exception e) {
            log.warn("[shadowPeerIdQuietly][hub({}) 影子会员解析失败，返回 null]", hubId, e);
            return null;
        }
    }

    // ==================== Admin ====================

    public Map<String, Object> adminDevicePage(long tenant, int page, int size, Integer status, String nameLike) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", repo.devicePage(tenant, page, size, status, nameLike));
        result.put("total", repo.deviceCount(tenant, status, nameLike));
        return result;
    }
    public Map<String, Object> adminAuthPage(long tenant, int page, int size, Integer status, Long hub) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", repo.authPage(tenant, page, size, status, hub));
        result.put("total", repo.authCount(tenant, status, hub));
        return result;
    }
    public Map<String, Object> adminCallPage(long tenant, int page, int size, Integer status, Integer direction, Long hub) {
        var list = new ArrayList<Map<String, Object>>();
        for (var row : repo.callAdminPage(tenant, page, size, status, direction, hub)) list.add(view(row));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", repo.callAdminCount(tenant, status, direction, hub));
        return result;
    }

    // ==================== 行视图（guard 惯例：string id + epoch millis） ====================

    public Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("callId", row.get("call_id"));
        v.put("memberId", row.get("member_id"));
        v.put("hubDeviceId", row.get("hub_device_id"));
        v.put("direction", row.get("direction"));
        v.put("mediaType", row.get("media_type"));
        v.put("status", row.get("status"));
        v.put("endReason", row.get("end_reason"));
        v.put("startTime", millis(row.get("start_time")));
        v.put("connectTime", millis(row.get("connect_time")));
        v.put("endTime", millis(row.get("end_time")));
        v.put("memberReportTime", millis(row.get("member_report_time")));
        v.put("deviceReportTime", millis(row.get("device_report_time")));
        return v;
    }
    private static Long millis(Object timestamp) {
        return timestamp == null ? null : ((Timestamp) timestamp).getTime();
    }
}
