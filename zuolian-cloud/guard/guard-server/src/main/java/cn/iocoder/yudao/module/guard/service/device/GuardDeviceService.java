package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.im.api.ImGuardDeviceApi;
import cn.iocoder.yudao.module.iot.api.guard.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import jakarta.annotation.Resource;
import java.util.*;

/** [IOT-DEPLOY] Guard owns authorization/session/report. IoT only via API (local or
 * Feign), never IoT tables. Report access additionally checks the initiating member.
 */
@Service
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardDeviceService {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(GuardDeviceService.class);
    @Resource private GuardDeviceRepository repo;
    @Resource private IotGuardDeviceApi iot;
    @Resource private ImGuardDeviceApi imGuard;
    @Resource private Environment environment;
    @Resource private org.springframework.data.redis.core.StringRedisTemplate realtimeRedis;
    /** [IOT-DEPLOY] 2026-11-10 mirrors yudao.iot.emqx.publisher.topic-prefix (IoT side, default
     * guard/realtime/v1) for H1's mqttTopic assembly; keep both sides in sync when customized. */
    @Value("${guard.device.realtime-topic-prefix:guard/realtime/v1}")
    private String realtimeTopicPrefix;
    private String key() {
        String k=environment.getProperty("guard.device.iot-service-key", "");
        if(k.length()<32) throw new ServiceException(503,"尚未配置IoT内部调用凭据");return k;
    }
    private static void page(int page,int size) {
        if(page<1 || page>10000 || size<1 || size>100) throw new ServiceException(400,"分页参数无效");
    }
    public IotGuardDeviceSnapshot device(long tenant,long member,long device) {
        repo.access(tenant,member,device);
        var rows=iot.snapshots(key(),List.of(device),tenant).getCheckedData();
        if(rows.isEmpty()) throw new ServiceException(404,"设备已删除或不可用");return rows.get(0);
    }
    public Map<String,Object> detail(long tenant,long member,long device) {
        var snapshot=device(tenant,member,device);var grant=repo.access(tenant,member,device);
        Map<String,Object> view=new LinkedHashMap<>();
        view.put("deviceId",snapshot.deviceId());view.put("name",snapshot.name());
        view.put("deviceType",snapshot.deviceType());view.put("state",snapshot.state());
        view.put("productId",snapshot.productId());view.put("gatewayId",snapshot.gatewayId());
        view.put("serialNo",snapshot.serialNo());view.put("quickCheckSupported",snapshot.quickCheckSupported());
        view.put("templateKey",snapshot.templateKey());
        view.put("metrics",snapshot.metrics());view.put("monitoring",snapshot.monitoring());
        view.put("subjectId",grant.get("subject_id"));view.put("subjectName",grant.get("name"));
        // [IOT-DEPLOY] 2026-12-02 设备详情契约补全（小程序维森展示 + 主控详情分流，用户规则）：
        // protocolType/serial——维森「更换 WiFi」入口与 BLE 配网页「本机」匹配依赖（此前仅 bind 返回，detail 缺失）；
        // hubDeviceId——守护绑定行的主控（主控本身=自身 id），子设备「留言」据此跳主控详情；
        // isHub/hubPeerId——主控详情「聊天（文字/语音/图片）」直开影子会话；仅本设备是主控时解析 peerId。
        // 全部 quiet 解析：失败/缺失返回 null，绝不阻断详情主体。IoT/IM 仅经 API（IOT-02/03）。
        if(snapshot.protocolType()!=null) view.put("protocolType",snapshot.protocolType());
        view.put("serial",snapshot.serialNo());
        Long hub=hubOfDeviceQuietly(tenant,device,grant);
        view.put("hubDeviceId",hub);
        boolean isHub=hub!=null&&hub.longValue()==device;
        view.put("isHub",isHub);
        if(isHub) view.put("hubPeerId",hubShadowPeerIdQuietly(tenant,hub));
        return view;
    }
    /** device → 主控 id：守护绑定行（guard_subject_device.hub_device_id）优先，缺失兜底守护对象行；
     * 主控设备自身的绑定行 hub 即自身 id（统一绑定规则）。查询失败返回 null，不阻断详情。 */
    private Long hubOfDeviceQuietly(long tenant,long device,Map<String,Object> grant) {
        try {
            Long hub=repo.deviceHub(tenant,device);
            if(hub==null && grant.get("subject_id")!=null)
                hub=repo.subjectHub(tenant,String.valueOf(grant.get("subject_id")));
            return hub;
        } catch(Exception e) {
            log.warn("[hubOfDeviceQuietly][tenant({}) device({}) 主控解析失败，返回 null]",tenant,device,e);
            return null;
        }
    }
    /** hub → IM 影子会员 peerId（iot.hubIdentityById 反解 deviceName + im.deviceMember），与
     * GuardVoipService.shadowPeerIdQuietly 同一契约；凭据未配置/查询失败返回 null（前端降级提示）。 */
    private String hubShadowPeerIdQuietly(long tenant,long hub) {
        String imKey=environment.getProperty("guard.device.im-service-key","");
        if(imKey.length()<32) return null;
        try {
            var identity=iot.hubIdentityById(key(),hub,tenant).getCheckedData();
            if(identity==null||identity.deviceName()==null) return null;
            var shadow=imGuard.deviceMember(imKey,tenant,new ImGuardDeviceApi.DeviceMemberQuery(identity.deviceName())).getCheckedData();
            return shadow==null?null:String.valueOf(shadow.memberId());
        } catch(Exception e) {
            log.warn("[hubShadowPeerIdQuietly][hub({}) 影子会员解析失败，返回 null]",hub,e);
            return null;
        }
    }
    /** [IOT-DEPLOY] 2026-12-02 主控详情子设备管理（用户规则：主控里可解绑/绑定子设备）：
     * member 须对主控有授权（repo.access）；列表=主控守护对象下绑定设备（排除主控自身），
     * 元数据经 IoT snapshots（IOT-03：guard 不读 iot 表）。只读；subjectId/subjectName 供
     * 「绑定新子设备」预选守护对象（add.vue/BLE 配网页 subjectId 参数）。 */
    public Map<String,Object> hubSubDevices(long tenant,long member,long hub) {
        repo.access(tenant,member,hub);
        var subjects=repo.hubSubjects(tenant,hub);
        var subjectIds=subjects.stream().map(x->String.valueOf(x.get("subjectId"))).toList();
        var bindings=repo.subjectDevices(tenant,subjectIds);
        var ids=bindings.stream().map(x->((Number)x.get("device_id")).longValue())
                .filter(id->id!=hub).distinct().toList();
        var snapshots=ids.isEmpty()?List.<IotGuardDeviceSnapshot>of():iot.snapshots(key(),ids,tenant).getCheckedData();
        var byId=new HashMap<String,IotGuardDeviceSnapshot>();
        snapshots.forEach(x->byId.put(x.deviceId(),x));
        var list=new ArrayList<Map<String,Object>>();
        var seen=new HashSet<Long>();
        for(var b:bindings) {
            long id=((Number)b.get("device_id")).longValue();
            if(id==hub||!seen.add(id)) continue;
            var snap=byId.get(String.valueOf(id));
            var item=new LinkedHashMap<String,Object>();
            item.put("deviceId",String.valueOf(id));
            item.put("name",snap==null?"设备已删除":snap.name());
            item.put("serialNo",snap==null?null:snap.serialNo());
            item.put("state",snap==null?null:snap.state());
            item.put("deviceType",snap==null?null:snap.deviceType());
            item.put("protocolType",snap==null?null:snap.protocolType());
            item.put("templateKey",snap==null?null:snap.templateKey());
            item.put("subjectId",b.get("subject_id"));
            list.add(item);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("list",list);
        result.put("subjectId",subjects.isEmpty()?null:subjects.get(0).get("subjectId"));
        result.put("subjectName",subjects.isEmpty()?null:subjects.get(0).get("name"));
        return result;
    }
    /** [IOT-DEPLOY] 2026-12-02 主控详情解绑子设备：仅守护对象 owner 可操作（与 bind-hub 同规则）；
     * 主控自身不在此解绑（走「更换主控」链路）；ACTIVE 快检会话阻断（与 admin unassign 同规则，
     * 物理命令可能在途）。解绑后发 ACCESS 失效提示，App 下次拉取刷新授权集。幂等：重复解绑 404。 */
    public boolean hubUnbind(long tenant,long member,long device) {
        var grant=repo.access(tenant,member,device);
        String subject=String.valueOf(grant.get("subject_id"));
        if(!repo.ownedSubject(tenant,member,subject)) throw new ServiceException(403,"仅守护对象创建者可解绑设备");
        Long hub=repo.deviceHub(tenant,device);
        if(hub!=null&&hub.longValue()==device) throw new ServiceException(409,"主控设备请通过更换主控解绑");
        if(repo.activeSession(tenant,device)) throw new ServiceException(409,"设备有进行中的检测，请先结束或等待完成后再解绑");
        repo.unassign(tenant,device,subject);
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
        return true;
    }
    public Map<String,Object> devices(long tenant,long member,int page,int size) {
        page(page,size);var grants=repo.devicePage(tenant,member,page,size);
        var ids=grants.stream().map(x->((Number)x.get("device_id")).longValue()).toList();
        var snapshots=iot.snapshots(key(),ids,tenant).getCheckedData();
        var byId=new HashMap<String,IotGuardDeviceSnapshot>();snapshots.forEach(x->byId.put(x.deviceId(),x));
        var list=new ArrayList<Map<String,Object>>();
        for(var grant:grants) {
            var row=new LinkedHashMap<String,Object>();String id=grant.get("device_id").toString();
            row.put("deviceId",id);row.put("subjectId",grant.get("subject_id"));row.put("subjectName",grant.get("subject_name"));
            row.put("device",byId.get(id));row.put("available",byId.containsKey(id));list.add(row);
        }
        return Map.of("list",list,"total",repo.deviceCount(tenant,member));
    }
    /** [IOT-DEPLOY] 2026-11-05 two-step bind flow (07 design, K1-K5 confirmed). App login context only:
     * identity comes from the security framework; no admin permission required. IoT strictly via API.
     * 2026-11-06 step-1 accepts the label serial (the id printed on the label/QR, letters allowed);
     * IoT resolves it, and the platform id is echoed back for step-2 and all later calls. */
    public Map<String,Object> bindDevice(long tenant,long member,String device) {
        if(device==null || device.isBlank() || device.trim().length()>64) throw new ServiceException(400,"设备编号无效（1~64字）");
        var rows=iot.snapshotsBySerial(key(),List.of(device.trim()),tenant).getCheckedData();
        if(rows.isEmpty()) throw new ServiceException(404,"设备不存在");
        var snapshot=rows.get(0);
        repo.bindUserDevice(tenant,member,Long.parseLong(snapshot.deviceId()));
        // [IOT-DEPLOY] Subscription configuration belongs to IoT (local API / standalone Feign).
        // The member binding is already durable. On RPC/config failure return an error; repeating
        // this same bind repairs it idempotently, never hides failure or starts monitoring.
        IotGuardDeviceApi.Subscription subscription=null;
        if(Objects.equals(snapshot.deviceType(),3))
            subscription=iot.ensureSubscription(key(),Long.parseLong(snapshot.deviceId()),tenant).getCheckedData();
        // [IOT-DEPLOY] 2026-11-15 14 设计 §3.3 语义修正（user rule：家属↔中控绑定由守护对象 owner+hub 承载）：
        // IM 好友统一挂【中控影子】——绑的设备是中控本身则直接用其名；普通设备用其守护绑定行的 hub。
        // 普通设备从未挂守护对象时 hub 未知 → 本次不建（step-2 绑定或中控上线换 token 时自愈，不阻断绑定）。
        // 2026-11-16 28 设计 §五：displayName=hub 下守护对象名；step-1 新设备常无绑定 → null，
        // step-2 bindSubjectDevice 钩子会带 subjectName 补齐（IM 侧 else-if 单向刷新）。
        Long deviceMemberId=bindImFriendQuietly(tenant,member,hubImName(tenant,Long.parseLong(snapshot.deviceId())),hubDisplayName(tenant,snapshot.deviceId()));
        Map<String,Object> view=new LinkedHashMap<>();
        view.put("deviceId",snapshot.deviceId());view.put("deviceName",snapshot.name());
        if(subscription!=null) view.put("subscriptionState",subscription.state());
        // [IOT-DEPLOY] 2026-11-17 BLE 配网分流（用户规则：维森床垫 protocolType=weisensing，App 输入 S/N 标签号
        // 绑定后按 protocolType 分流跳蓝牙配网页而非选人 sheet；productId 一并透传便于端侧核对）。
        if(snapshot.protocolType()!=null) view.put("protocolType",snapshot.protocolType());
        if(snapshot.productId()!=null) view.put("productId",snapshot.productId());
        if(deviceMemberId!=null) view.put("deviceMemberId", deviceMemberId);
        return view;
    }
    /** [IOT-DEPLOY] 2026-11-15 设备→中控名（XXSH device_name，与 X-Hub-Id/hubImToken 同一命名空间——
     * 绝不用 snapshots().name，nickname 会裂影子）：中控设备返回自身名；普通设备返回其守护
     * 绑定行（guard_subject_device.hub_device_id）的中控名；无中控关系返回 null。 */
    private String hubImName(long tenant,long deviceId) {
        try {
            var self=iot.hubIdentityById(key(),deviceId,tenant).getCheckedData();
            if(self!=null) return self.deviceName();
            Long hub=repo.deviceHub(tenant,deviceId);
            if(hub==null) return null;
            var identity=iot.hubIdentityById(key(),hub,tenant).getCheckedData();
            return identity==null?null:identity.deviceName();
        } catch (Exception e) {
            log.warn("[hubImName][tenant({}) device({}) 中控名解析失败，本次不建 IM 好友]",tenant,deviceId,e);
            return null;
        }
    }
    /** [IOT-DEPLOY] 2026-11-14 14 设计 §3.3 + 2026-11-15 语义修正：deviceName 一律为【中控名 XXSH…】
     * （与 hubImToken/X-Hub-Id 同源）；null/空表示无中控关系，直接跳过。im-service-key 未配置
     * （<32 字符）视为 IM 留言功能未启用，返回 null；调用异常仅告警——好友自动建立幂等，
     * 重新绑定或中控上线时自愈，永不阻断绑定主流程。displayName=守护对象名（28 设计 §五，
     * 家属侧 IM 备注与小程序会话标题），IM 侧同名幂等跳过、null/空永不覆盖。 */
    private Long bindImFriendQuietly(long tenant,long member,String deviceName,String displayName) {
        if(deviceName==null || deviceName.isBlank()) return null;
        String imKey=environment.getProperty("guard.device.im-service-key","");
        if(imKey.length()<32) return null;
        try {
            var friend=imGuard.bindFriend(imKey,tenant,
                    new ImGuardDeviceApi.BindFriendQuery(member,deviceName,displayName)).getCheckedData();
            return friend.deviceMemberId();
        } catch (Exception e) {
            log.warn("[bindImFriendQuietly][tenant({}) member({}) hub({}) IM 好友建立失败，不阻断绑定]",
                    tenant,member,deviceName,e);
            return null;
        }
    }
    /** [IOT-DEPLOY] 2026-11-16 28 设计 §五：hub 1v1 守护对象名（设备绑定钩子 displayName 来源）；
     * hub 下无守护对象/查询异常返回 null（IM 侧 null 永不覆盖已有备注）。 */
    private String hubSubjectName(long tenant,long hub) {
        try {
            var subjects=repo.hubSubjects(tenant,hub);
            if(subjects.isEmpty() || subjects.get(0).get("name")==null) return null;
            return String.valueOf(subjects.get(0).get("name"));
        } catch (Exception e) {
            log.warn("[hubSubjectName][tenant({}) hub({}) 守护对象名解析失败，本次不写备注]",tenant,hub,e);
            return null;
        }
    }
    /** [IOT-DEPLOY] 2026-11-16 28 设计 §五：bindDevice（step-1）钩子的 displayName——按设备解析
     * hub（中控=自身，普通设备=守护绑定行 hub）再取守护对象名；与 hubImName 同一解析规则。 */
    private String hubDisplayName(long tenant,String deviceId) {
        try {
            long device=Long.parseLong(deviceId);
            var self=iot.hubIdentityById(key(),device,tenant).getCheckedData();
            Long hub=self!=null?self.deviceId():repo.deviceHub(tenant,device);
            return hub==null?null:hubSubjectName(tenant,hub);
        } catch (Exception e) {
            log.warn("[hubDisplayName][tenant({}) device({}) 守护对象名解析失败，本次不写备注]",tenant,deviceId,e);
            return null;
        }
    }
    public Map<String,Object> createMySubject(long tenant,long member,String name) {
        if(name==null || name.isBlank() || name.trim().length()>64) throw new ServiceException(400,"角色名称无效（1~64字）");
        name=name.trim();
        return Map.of("subjectId",repo.createOwnedSubject(tenant,member,name),"name",name);
    }
    /** [IOT-DEPLOY] 2026-11-07 home flow: hubDeviceId lets the App map subject -> control-hub without an admin call. */
    public List<Map<String,Object>> mySubjectList(long tenant,long member) {
        return repo.mySubjects(tenant,member).stream().map(x->{
            Map<String,Object> row=new java.util.LinkedHashMap<>();
            row.put("subjectId",x.get("id"));row.put("name",x.get("name"));row.put("hubDeviceId",x.get("hub_device_id"));
            return row;
        }).toList();
    }
    public Map<String,Object> bindSubjectDevice(long tenant,long member,long device,String subject) {
        var rows=iot.snapshots(key(),List.of(device),tenant).getCheckedData();
        if(rows.isEmpty()) throw new ServiceException(404,"设备已删除或不可用");
        // [IOT-DEPLOY] 2026-11-14 统一绑定规则（user rule：以小程序为准 + 主控↔守护 1v1）：绑定前用 IoT
        // hubIdentityById 判定该设备是否中控产品（null data=普通设备）。中控 → 绑定即把主控设备ID写入
        // 守护对象行（先绑定主控设备ID）；普通设备 → 守护对象行必须已有主控设备ID（repository 409 引导）。
        var hubIdentity=iot.hubIdentityById(key(),device,tenant).getCheckedData();
        var result=repo.bindSubjectDevice(tenant,member,device,subject,hubIdentity==null?null:hubIdentity.deviceId());
        // Binding commit precedes grant; grant is idempotent and runs in its own transaction.
        repo.grant(tenant,subject,member,true,"OWNER");
        // Pub/Sub is only an invalidation hint (same rule as admin grant).
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
        // [IOT-DEPLOY] 2026-11-15 IM 钩子（14 设计 §3.3 语义修正）：绑定行落库后给绑定者建立与【中控影子】的
        // 好友——中控绑定自带 hub 名；普通设备绑定行 hub 即守护对象 hub（409 已保证非空）。幂等可重放，不阻断。
        // 2026-11-16 28 设计 §五：displayName=本次绑定的守护对象名（bindSubjectDevice 返回 subjectName）。
        String imName=hubIdentity!=null?hubIdentity.deviceName():hubImName(tenant,device);
        bindImFriendQuietly(tenant,member,imName,(String)result.get("subjectName"));
        return result;
    }
    /** [IOT-DEPLOY] 2026-11-17 App 自助绑定主控（user rule：主控可后补、不强制，App/后台皆可）：与
     * 写守护对象行并级联绑定行。2026-11-18 App 新绑定替换旧主控关联，保留 1v1，原守护对象和
     * 历史数据不删除；不校验中控产品身份。入参为设备编号字符串（标签 SN
     * 可含字母，纯数字时按平台 id 兜底，与 assign/bindDevice 同链）；仅守护对象 owner 可操作。 */
    public Map<String,Object> bindMySubjectHub(long tenant,long member,String subject,String hub) {
        if(hub==null || hub.isBlank() || hub.trim().length()>64) throw new ServiceException(400,"主控设备编号无效（1~64字）");
        if(!repo.ownedSubject(tenant,member,subject)) throw new ServiceException(403,"守护对象不存在或不属于当前用户");
        String trimmed=hub.trim();
        var rows=iot.snapshotsBySerial(key(),List.of(trimmed),tenant).getCheckedData();
        if(rows.isEmpty() && trimmed.matches("\\d{1,19}"))
            rows=iot.snapshots(key(),List.of(Long.parseLong(trimmed)),tenant).getCheckedData();
        if(rows.isEmpty()) throw new ServiceException(404,"主控设备不存在");
        long platformId=Long.parseLong(rows.get(0).deviceId());
        repo.replaceSubjectHub(tenant,subject,platformId);
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
        return Map.of("subjectId",subject,"hubDeviceId",platformId);
    }
    // ---- Control-hub screen view (11 design §2, D14 2026-11-10): device-view APIs, no member login. ----
    /** [IOT-DEPLOY] X-Hub-Id (XXSH deviceName) resolution result: hub id + tenant recovered from the
     * IoT device row; deviceName is echoed for responses. Tenant is NEVER taken from request headers. */
    public record HubContext(String deviceName,long hub,long tenant) { }
    /** [IOT-DEPLOY] 2026-11-10 hub self-identity (11 design §2): guard calls the IoT internal API
     * (never iot_device directly); 401 = hub not onboarded, 403 = device exists but is not a
     * guardHub product. Idempotent read — safe to re-resolve on every request. */
    public HubContext hub(String deviceName) {
        if(deviceName==null || deviceName.isBlank()) throw new ServiceException(401,"缺少X-Hub-Id请求头");
        String trimmed=deviceName.trim();
        var identity=iot.hubIdentity(key(),new IotGuardDeviceApi.HubQuery(trimmed)).getCheckedData();
        if(identity==null || identity.deviceId()==null || identity.tenantId()==null) throw new ServiceException(401,"主控设备未建档");
        return new HubContext(trimmed,identity.deviceId(),identity.tenantId());
    }
    /** [IOT-DEPLOY] 2026-11-14 14 设计 §2.2：中控凭 X-Hub-Id 换 IM WS token（设备影子会员的 MEMBER
     * accessToken，连 /infra/ws 收家属文字/语音留言）。影子懒创建幂等；凭据缺失 503（显式失败：
     * 与绑定钩子的静默语义不同——设备主动请求通道时必须让调用方知道功能未就绪）。 */
    public Map<String,Object> hubImToken(HubContext ctx) {
        String imKey=environment.getProperty("guard.device.im-service-key","");
        if(imKey.length()<32) throw new ServiceException(503,"尚未配置IM设备通道凭据");
        // [IOT-DEPLOY] 2026-11-15 上线自愈（幂等）：签 token 前把 hub 关联会员（守护对象 owner ∪ 启用
        // 授权成员，repo.hubMembers 同一集合）补建为中控影子好友——覆盖老绑定/漏钩子场景（家属绑普通
        // 设备时代的旧影子关系不动，新关系在此补齐）。失败仅告警，不影响 token 签发。
        bindHubFriendsQuietly(ctx,imKey);
        var token=imGuard.deviceToken(imKey,ctx.tenant(),
                new ImGuardDeviceApi.DeviceTokenQuery(ctx.deviceName())).getCheckedData();
        Map<String,Object> view=new LinkedHashMap<>();
        view.put("memberId",token.memberId());view.put("accessToken",token.accessToken());
        view.put("expiresTime",token.expiresTime());return view;
    }
    /** hub 关联会员批量补建好友：单个失败告警继续（其余会员不受影响），集合查询失败整体跳过。
     * 2026-11-16 28 设计 §五：hub 1v1 守护对象名作为 displayName 补写（存量会话在换 token 自愈时
     * 升级为守护对象名标题；查不到守护对象传 null——IM 侧 null 永不覆盖已有备注）。 */
    private void bindHubFriendsQuietly(HubContext ctx,String imKey) {
        try {
            String displayName=hubSubjectName(ctx.tenant(),ctx.hub());
            for(var row:repo.hubMembers(ctx.tenant(),ctx.hub())) {
                Object id=row.get("memberId");
                if(id==null) continue;
                try {
                    imGuard.bindFriend(imKey,ctx.tenant(),
                            new ImGuardDeviceApi.BindFriendQuery(((Number)id).longValue(),ctx.deviceName(),displayName));
                } catch (Exception e) {
                    log.warn("[bindHubFriendsQuietly][hub({}) member({}) 好友补建失败，继续]",ctx.deviceName(),id,e);
                }
            }
        } catch (Exception e) {
            log.warn("[bindHubFriendsQuietly][hub({}) 关联会员查询失败，跳过补建]",ctx.deviceName(),e);
        }
    }
    /** [IOT-DEPLOY] 2026-11-14 14 设计 §5：后台「中控设备管理页」总览聚合 —— hub 身份（与 X-Hub-Id 同源解析）
     * + 守护对象 + 绑定家属 + 影子会员只读查询。影子查询用 deviceMember 契约（不建不签）：IM 未启用
     * 时 imEnabled=false，影子未建档时 shadowMember=null，其余数据照常返回——总览尽力展示，不因 IM
     * 环节未就绪而整体失败（与 hubImToken 的 503 显式失败语义不同：那是对设备主动请求通道的应答）。 */
    public Map<String,Object> hubImOverview(HubContext ctx) {
        Map<String,Object> view=new LinkedHashMap<>();
        view.put("deviceName",ctx.deviceName());
        view.put("hubDeviceId",ctx.hub());
        view.put("tenantId",ctx.tenant());
        view.put("subjects",repo.hubSubjects(ctx.tenant(),ctx.hub()));
        view.put("boundMembers",repo.hubMembers(ctx.tenant(),ctx.hub()));
        String imKey=environment.getProperty("guard.device.im-service-key","");
        if(imKey.length()<32) { view.put("imEnabled",false);view.put("shadowMember",null);return view; }
        view.put("imEnabled",true);
        view.put("shadowMember",shadowMemberQuietly(ctx,imKey));
        return view;
    }
    /** 影子查询失败仅告警返回 null：管理页不应因 IM 侧瞬时故障丢掉 subjects/家属等非 IM 数据。 */
    private Map<String,Object> shadowMemberQuietly(HubContext ctx,String imKey) {
        try {
            var member=imGuard.deviceMember(imKey,ctx.tenant(),
                    new ImGuardDeviceApi.DeviceMemberQuery(ctx.deviceName())).getCheckedData();
            if(member==null) return null;
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("memberId",member.memberId());row.put("nickname",member.nickname());
            row.put("mobile",member.mobile());return row;
        } catch (Exception e) {
            log.warn("[shadowMemberQuietly][device({}) 影子会员查询失败，不影响总览]",ctx.deviceName(),e);
            return null;
        }
    }
    /** [IOT-DEPLOY] 2026-11-10 hub H1 (11 design §2): subjects + bound devices + IoT snapshot metrics
     * + mqttTopic (guard/realtime/v1/{deviceId}) so the screen subscribes with zero topic assembly.
     * Unbound devices are not shown (D11); missing snapshots keep available=false (never fake online). */
    public Map<String,Object> hubDevices(HubContext ctx) {
        var subjects=repo.hubSubjects(ctx.tenant(),ctx.hub());
        var subjectIds=subjects.stream().map(x->x.get("subjectId").toString()).toList();
        var bindings=repo.subjectDevices(ctx.tenant(),subjectIds);
        var ids=bindings.stream().map(x->((Number)x.get("device_id")).longValue()).distinct().toList();
        List<IotGuardDeviceSnapshot> snapshots=ids.isEmpty()?List.of():iot.snapshots(key(),ids,ctx.tenant()).getCheckedData();
        var byId=new HashMap<String,IotGuardDeviceSnapshot>();
        snapshots.forEach(x->byId.put(x.deviceId(),x));
        var devicesBySubject=new HashMap<String,List<Map<String,Object>>>();
        for(var b:bindings) {
            String sid=b.get("subject_id").toString();
            String did=b.get("device_id").toString();
            var snap=byId.get(did);
            var row=new LinkedHashMap<String,Object>();
            row.put("deviceId",did);
            row.put("name",snap==null?"设备已删除":snap.name());
            row.put("deviceType",snap==null?null:snap.deviceType());
            row.put("state",snap==null?null:snap.state());
            row.put("serialNo",snap==null?null:snap.serialNo());
            row.put("quickCheckSupported",snap!=null && snap.quickCheckSupported());
            row.put("metrics",snap==null?null:snap.metrics());
            row.put("monitoring",snap==null?null:snap.monitoring());
            row.put("available",snap!=null);
            row.put("mqttTopic",realtimeTopicPrefix+"/"+did);
            devicesBySubject.computeIfAbsent(sid,k->new ArrayList<>()).add(row);
        }
        var list=new ArrayList<Map<String,Object>>();
        for(var s:subjects) {
            var row=new LinkedHashMap<String,Object>();
            row.put("subjectId",s.get("subjectId"));
            row.put("name",s.get("name"));
            row.put("devices",devicesBySubject.getOrDefault(s.get("subjectId").toString(),List.of()));
            list.add(row);
        }
        return Map.of("hub",ctx.deviceName(),"subjects",list);
    }
    /** [IOT-DEPLOY] 2026-11-10 hub H2 (11 design §2): subject switch list for the screen (hub scope,
     * includes admin-created subjects bound to this hub). */
    public Map<String,Object> hubSubjectsView(HubContext ctx) {
        return Map.of("hub",ctx.deviceName(),"subjects",repo.hubSubjects(ctx.tenant(),ctx.hub()));
    }
    /** [IOT-DEPLOY] 2026-11-10 hub H3 (11 design §2): device-scoped history (any initiator) + reportUrl
     * with the same inbox rule as the member view. Hub-started sessions (member_id=0) appear here and
     * NOT in the member's owned() list — H3 is the hub screen's entry for them. */
    public Map<String,Object> hubHistoryView(HubContext ctx,long device,int page,int size) {
        page(page,size);
        repo.hubBinding(ctx.tenant(),ctx.hub(),device);
        var rows=repo.hubHistory(ctx.tenant(),device,page,size);
        if(rows.isEmpty()) return Map.of("list",List.of(),"total",0L);
        var urls=repo.reportUrls(rows.get(0).get("serial_no").toString(),
            rows.stream().map(r->r.get("report_id").toString()).toList());
        var list=rows.stream().map(r->{var v=view(r);v.put("reportUrl",urls.get(r.get("report_id").toString()));return v;}).toList();
        return Map.of("list",list,"total",repo.hubHistoryCount(ctx.tenant(),device));
    }
    /** [IOT-DEPLOY] 2026-11-10 hub H4 (11 design §2): quick-check start from the screen. Same state
     * machine as the member start (capability check, in-flight guard, idempotent request id, physical
     * command outside the transaction, UNKNOWN without retry); the hub binding replaces the member
     * access() check and the session stores member_id=0 (hub origin, device-scoped). */
    public Map<String,Object> hubStart(HubContext ctx,long device,String request) {
        if(request==null || !request.matches("[A-Za-z0-9_.:-]{1,64}")) throw new ServiceException(400,"X-Request-Id格式错误");
        var binding=repo.hubBinding(ctx.tenant(),ctx.hub(),device);
        var previous=repo.previousRequest(ctx.tenant(),0,device,request);
        if(previous!=null) return view(previous);
        var snapshots=iot.snapshots(key(),List.of(device),ctx.tenant()).getCheckedData();
        if(snapshots.isEmpty()) throw new ServiceException(404,"设备已删除或不可用");
        var snapshot=snapshots.get(0);
        if(!snapshot.quickCheckSupported()) throw new ServiceException(400,"此设备不支持快检或来源配置不可用");
        if(Set.of("monitoring","starting","stopping","unknown").contains(snapshot.monitoring().getOrDefault("status","idle")))
            throw new ServiceException(409,"设备正在监测或命令待确认，请先处理原检测任务");
        var row=repo.reserve(ctx.tenant(),0,device,binding.get("subject_id").toString(),snapshot.serialNo(),request);
        String id=row.get("id").toString();
        if(Boolean.TRUE.equals(row.get("new_session"))) {
            boolean confirmed=false;
            String failureReason=null;
            try {
                var response=iot.command(key(),new IotGuardDeviceApi.Command(device,snapshot.serialNo(),row.get("report_id").toString(),"start"),ctx.tenant()).getCheckedData();
                confirmed=Set.of("monitoring","completed").contains(response.get("status"));
            } catch(Exception failure) {
                /* May have reached supplier: UNKNOWN, no start retry. [IOT-DEPLOY] 2026-11-18 失败原因（IoT 侧
                 * 已脱敏的供应商错误）透传到会话 last_error，小程序点开始快检即可看到三方真实报错。 */
                failureReason=failure instanceof ServiceException && failure.getMessage()!=null
                        ? failure.getMessage() : failure.getClass().getSimpleName();
            }
            repo.startResult(ctx.tenant(),id,confirmed,failureReason);
        }
        return view(repo.hubSession(ctx.tenant(),ctx.hub(),id));
    }
    /** [IOT-DEPLOY] 2026-11-10 hub H4 status/stop: hub-scoped session view — device ownership via the
     * binding, never member identity. Stop mirrors the member stop (version guard, single command,
     * RECONCILIATION_REQUIRED on unknown result). */
    public Map<String,Object> hubStatus(HubContext ctx,String id) { return view(repo.hubSession(ctx.tenant(),ctx.hub(),id)); }
    public Map<String,Object> hubStop(HubContext ctx,String id,int version) {
        var row=repo.hubSession(ctx.tenant(),ctx.hub(),id);
        if(Set.of("STOPPED","FINISHED").contains(row.get("lifecycle_status"))) return view(row);
        if(!repo.requestStop(ctx.tenant(),id,version)) throw new ServiceException(409,"状态已变化，请刷新后确认");
        boolean success=false;
        try {
            var response=iot.command(key(),new IotGuardDeviceApi.Command(((Number)row.get("device_id")).longValue(),row.get("serial_no").toString(),row.get("report_id").toString(),"stop"),ctx.tenant()).getCheckedData();
            success=Set.of("stopped","completed").contains(response.get("status"));
        } catch(Exception failure) { /* Never automatically send a second stop. */ }
        repo.stopResult(ctx.tenant(),id,success);
        return view(repo.hubSession(ctx.tenant(),ctx.hub(),id));
    }
    public Map<String,Object> start(long tenant,long member,long device,String request) {
        return start(tenant,member,device,request,null);
    }
    /** [IOT-DEPLOY] Explicit replacement retains member ownership; a busy IoT snapshot also
     * triggers stopBeforeNewQuickCheck. Stop version checks and IoT exact-report locks serialize commands.
     * A new MySQL slot is reserved
     * only after confirmed stop; the original request key still deduplicates the new start.
     * Uses the same IoT API for local and remote deployment. */
    public Map<String,Object> start(long tenant,long member,long device,String request,String replaceSessionId) {
        if(request==null || !request.matches("[A-Za-z0-9_.:-]{1,64}")) throw new ServiceException(400,"X-Request-Id格式错误");
        repo.access(tenant,member,device);
        var previous=repo.previousRequest(tenant,member,device,request);
        if(previous!=null) return status(tenant,member,previous.get("id").toString());
        var snapshot=device(tenant,member,device);
        if(!snapshot.quickCheckSupported()) throw new ServiceException(400,"此设备不支持快检或来源配置不可用");
        if(replaceSessionId!=null) {
            var old=repo.owned(tenant,member,replaceSessionId);
            if(((Number)old.get("device_id")).longValue()!=device
                    || !Objects.equals(old.get("serial_no"),snapshot.serialNo())) {
                throw new ServiceException(409,"旧监测任务与当前设备不匹配，请刷新后重试");
            }
            if(!Set.of("STOPPED","FINISHED").contains(old.get("lifecycle_status"))) {
                if("STARTING".equals(old.get("start_status")) || "STOP_REQUESTED".equals(old.get("lifecycle_status"))) {
                    throw new ServiceException(409,"上一条设备命令仍在执行，请稍后重试");
                }
                var stopped=stop(tenant,member,replaceSessionId,((Number)old.get("version")).intValue());
                if(!Set.of("STOPPED","FINISHED").contains(stopped.get("lifecycleStatus"))) {
                    throw new ServiceException(409,"旧监测未确认结束，请核实设备状态后重试");
                }
            }
            snapshot=device(tenant,member,device);
        }
        if(Set.of("monitoring","starting","stopping","unknown").contains(snapshot.monitoring().getOrDefault("status","idle")))
            stopBeforeNewQuickCheck(tenant,member,device,snapshot);
        var grant=repo.access(tenant,member,device);
        var row=repo.reserve(tenant,member,device,grant.get("subject_id").toString(),snapshot.serialNo(),request);
        String id=row.get("id").toString();
        if(Boolean.TRUE.equals(row.get("new_session"))) {
            boolean confirmed=false;
            String failureReason=null;
            try {
                var response=iot.command(key(),new IotGuardDeviceApi.Command(device,snapshot.serialNo(),row.get("report_id").toString(),"start"),tenant).getCheckedData();
                confirmed=Set.of("monitoring","completed").contains(response.get("status"));
            } catch(Exception failure) {
                /* May have reached supplier: UNKNOWN, no start retry. [IOT-DEPLOY] 2026-11-18 失败原因（IoT 侧
                 * 已脱敏的供应商错误）透传到会话 last_error，小程序点开始快检即可看到三方真实报错。 */
                failureReason=failure instanceof ServiceException && failure.getMessage()!=null
                        ? failure.getMessage() : failure.getClass().getSimpleName();
            }
            repo.startResult(tenant,id,confirmed,failureReason);
        }
        return status(tenant,member,id);
    }
    /** [IOT-DEPLOY] User-initiated start also resolves a previous IoT task (including an admin
     * task without a Guard session): stop the observed exact report once, then reserve/start the
     * new one. IoT's report comparison and command lock protect a newer concurrent task. Known
     * Guard sessions retain member/subject ownership and optimistic stop checks. No stop ACK =>
     * no new session or start command; repeated X-Request-Id still returns the same new session. */
    private void stopBeforeNewQuickCheck(long tenant,long member,long device,IotGuardDeviceSnapshot snapshot) {
        String report=snapshot.monitoring().get("reportId");
        if(report==null || !report.matches("[A-Za-z0-9_.:-]{1,31}"))
            throw new ServiceException(409,"原监测缺少有效报告号，无法确认结束，未启动新检测");
        var active=repo.activeDeviceSession(tenant,device);
        if(active!=null) {
            String id=active.get("id").toString();
            repo.owned(tenant,member,id);
            if(!Objects.equals(active.get("serial_no"),snapshot.serialNo()) || !Objects.equals(active.get("report_id"),report))
                throw new ServiceException(409,"原监测与设备当前报告不一致，请刷新后重试");
            // A stale Guard STARTING row is not proof of an in-flight supplier command.
            // IoT's actual command lock must decide whether exact-report stop may run.
            if("STOP_REQUESTED".equals(active.get("lifecycle_status")))
                throw new ServiceException(409,"上一条设备命令仍在执行，请稍后重试");
            var stopped=stop(tenant,member,id,((Number)active.get("version")).intValue());
            if(!Set.of("STOPPED","FINISHED").contains(stopped.get("lifecycleStatus")))
                throw new ServiceException(409,"原监测未确认结束，未启动新检测，请稍后重试");
            return;
        }
        var stopped=iot.command(key(),new IotGuardDeviceApi.Command(device,snapshot.serialNo(),report,"stop"),tenant).getCheckedData();
        if(!Set.of("stopped","completed").contains(stopped.get("status")))
            throw new ServiceException(409,"原监测未确认结束，未启动新检测，请稍后重试");
    }
    public Map<String,Object> status(long tenant,long member,String id) { return view(repo.owned(tenant,member,id)); }
    public Map<String,Object> report(long tenant,long member,String id) {
        var row=repo.owned(tenant,member,id);var result=view(row);var report=repo.report(tenant,id);
        result.put("reportData",report.isEmpty()?null:JsonUtils.parseTree(report.get("report_data").toString()));
        result.put("reportUrl",reportUrl(row));
        result.put("schemaVersion","zhongwuyun-simple-v1");return result;
    }
    public List<Map<String,Object>> history(long tenant,long member,long device,int page,int size) {
        return history(tenant,member,device,page,size,false);
    }
    public List<Map<String,Object>> history(long tenant,long member,long device,int page,int size,boolean reportOnly) {
        page(page,size);var rows=repo.history(tenant,member,device,page,size,reportOnly);
        if(rows.isEmpty()) return List.of();
        // Sessions of one device share the snapshot serial captured at start, so one batch lookup covers the page.
        var urls=repo.reportUrls(rows.get(0).get("serial_no").toString(),
            rows.stream().map(r->r.get("report_id").toString()).toList());
        return rows.stream().map(r->{var v=view(r);v.put("reportUrl",urls.get(r.get("report_id").toString()));return v;}).toList();
    }
    /** [IOT-DEPLOY] 2026-11-08 app report-url view: read the supplier RESULT callback payload
     * (tenant-less inbox keyed by serial+reportId) so the App can offer the H5 report link. */
    private String reportUrl(Map<String,Object> sessionRow) {
        var reportId=sessionRow.get("report_id").toString();
        return repo.reportUrls(sessionRow.get("serial_no").toString(),List.of(reportId)).get(reportId);
    }
    public Map<String,Object> stop(long tenant,long member,String id,int version) {
        var row=repo.owned(tenant,member,id);
        if(Set.of("STOPPED","FINISHED").contains(row.get("lifecycle_status"))) return view(row);
        if(!repo.requestStop(tenant,id,version)) throw new ServiceException(409,"状态已变化，请刷新后确认");
        boolean success=false;
        try {
            var response=iot.command(key(),new IotGuardDeviceApi.Command(((Number)row.get("device_id")).longValue(),row.get("serial_no").toString(),row.get("report_id").toString(),"stop"),tenant).getCheckedData();
            success=Set.of("stopped","completed").contains(response.get("status"));
        } catch(Exception failure) { /* Never automatically send a second stop. */ }
        repo.stopResult(tenant,id,success);return status(tenant,member,id);
    }
    public Map<String,Object> retry(long tenant,long member,String id,int version) {
        repo.owned(tenant,member,id);repo.retry(tenant,id,version);return status(tenant,member,id);
    }
    /** [IOT-DEPLOY] 2026-11-06 admin member guard view: subjects the member owns or is granted,
     * each with its bound devices. Device names/serials/state come from the IoT API, never IoT tables. */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public Map<String,Object> memberGuard(long tenant,long member) {
        if(member<=0) throw new ServiceException(400,"会员编号无效");
        var subjects=repo.memberSubjects(tenant,member);
        if(subjects.isEmpty()) return Map.of("list",List.of());
        var subjectIds=subjects.stream().map(x->x.get("id").toString()).toList();
        var devices=repo.subjectDevices(tenant,subjectIds);
        var deviceIds=devices.stream().map(x->((Number)x.get("device_id")).longValue()).distinct().toList();
        var snapshots=iot.snapshots(key(),deviceIds,tenant).getCheckedData();
        var byId=new HashMap<String,IotGuardDeviceSnapshot>();
        snapshots.forEach(x->byId.put(x.deviceId(),x));
        var devicesBySubject=new HashMap<String,List<Map<String,Object>>>();
        for(var d:devices) {
            String sid=d.get("subject_id").toString();
            String did=d.get("device_id").toString();
            var snap=byId.get(did);
            var row=new LinkedHashMap<String,Object>();
            row.put("deviceId",did);
            row.put("deviceName",snap==null?"设备已删除":snap.name());
            row.put("serialNo",snap==null?null:snap.serialNo());
            row.put("state",snap==null?null:snap.state());
            row.put("hubDeviceId",d.get("hub_device_id"));
            devicesBySubject.computeIfAbsent(sid,k->new ArrayList<>()).add(row);
        }
        var list=new ArrayList<Map<String,Object>>();
        for(var s:subjects) {
            String sid=s.get("id").toString();
            var row=new LinkedHashMap<String,Object>();
            var owner=s.get("owner_member_id");
            var enabled=s.get("grant_enabled");
            row.put("subjectId",sid);
            row.put("subjectName",s.get("name"));
            row.put("owner",owner!=null && ((Number)owner).longValue()==member);
            row.put("role",s.get("role"));
            row.put("enabled",enabled==null?null:((Number)enabled).intValue()==1);
            row.put("createTime",toEpochMilli(s.get("create_time")));
            row.put("hubDeviceId",s.get("hub_device_id"));
            row.put("devices",devicesBySubject.getOrDefault(sid,List.of()));
            list.add(row);
        }
        return Map.of("list",list);
    }
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void assign(long tenant,String device,String subject) {
        if(device==null || device.isBlank() || device.trim().length()>64) throw new ServiceException(400,"设备编号无效（1~64字）");
        String trimmed=device.trim();
        // [IOT-DEPLOY] 2026-11-15 输入语义对齐小程序（user rule：手输的是设备标签编号 SN，可含字母；
        // 前端数字组件曾吞掉字母输入导致「明明输了却提示为空」）：SN 优先解析（App bindDevice 同一
        // IoT 契约 snapshotsBySerial）；SN 未命中且为纯数字时按平台 id 兜底（admin 设备列表展示的
        // 数字 id 旧习惯）。两者皆空 -> 404。
        var rows=iot.snapshotsBySerial(key(),List.of(trimmed),tenant).getCheckedData();
        if(rows.isEmpty() && trimmed.matches("\\d{1,19}"))
            rows=iot.snapshots(key(),List.of(Long.parseLong(trimmed)),tenant).getCheckedData();
        if(rows.isEmpty()) throw new ServiceException(404,"设备不存在");
        long platformId=Long.parseLong(rows.get(0).deviceId());
        // [IOT-DEPLOY] 2026-11-15 admin 绑定对齐小程序 step-1（user rule：跟小程序一样先添加设备）：
        // 先把设备认领到守护对象 owner 名下（bindUserDevice 幂等，unassign 不删除，可反复绑定）。
        // 不认领的缺口：会员在 App 换绑该设备会被 bindSubjectDevice 的 403「请先添加该设备」拦住；
        // IM 好友沿用 App bindDevice 同规则静默自愈（SN 即标签编号，serialNo 为空时以设备名兜底 ——
        // 镜像 IoT snapshotsBySerial 的匹配顺序；失败不阻断绑定）。无 owner 的旧 admin 守护
        // （createSubject 时代）跳过认领，绑定行为不变。2026-11-16 28 设计 §五：displayName=守护对象名。
        var row=repo.subjectRow(tenant,subject);
        Object owner=row.get("owner_member_id");
        if(owner!=null) {
            long member=((Number)owner).longValue();
            repo.bindUserDevice(tenant,member,platformId);
            var snap=rows.get(0);
            bindImFriendQuietly(tenant,member,snap.serialNo()==null?snap.name():snap.serialNo(),(String)row.get("name"));
        }
        // 2026-11-14 统一绑定核心（user rule：以小程序为准）：中控绑定即写主控（1v1 校验），
        // 普通设备要求守护对象已有主控，换绑 last-write-wins。
        var hubIdentity=iot.hubIdentityById(key(),platformId,tenant).getCheckedData();
        repo.assign(tenant,platformId,subject,hubIdentity==null?null:hubIdentity.deviceId());
        // [IOT-DEPLOY] 2026-11-07: a newly bound device is visible to already-granted members immediately;
        // Pub/Sub is only an invalidation hint, the 5s DB reconciliation remains the fallback.
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
    }
    /** [IOT-DEPLOY] 2026-11-15 admin bind-flow device fuzzy search（user rule：绑定弹窗输入后下拉回显候选）：
     * Guard never reads iot_device — the LIKE search stays an IoT contract (searchDevices)；空关键字
     * 直接返回空列表（不清求 IoT，下拉即清空）。返回字段即下拉行所需，assign 输入优先取 serialNo。 */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public List<Map<String,Object>> searchDevices(long tenant,String keyword) {
        if(keyword==null || keyword.isBlank()) return List.of();
        String trimmed=keyword.trim();
        if(trimmed.length()>64) return List.of();
        var briefs=iot.searchDevices(key(),new IotGuardDeviceApi.KeywordQuery(trimmed,20),tenant).getCheckedData();
        var list=new ArrayList<Map<String,Object>>();
        for(var b:briefs) {
            var row=new LinkedHashMap<String,Object>();
            row.put("deviceId",b.deviceId());row.put("deviceName",b.name());
            row.put("serialNo",b.serialNo());row.put("deviceType",b.deviceType());
            row.put("templateKey",b.templateKey());
            list.add(row);
        }
        return list;
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard create (10_ design §4.1): create a subject owned by the
     * member, optionally bound to a control-hub device id (validated via the IoT API). OWNER grant runs in
     * its own transaction — an owner without a grant row would 403 on access(). No ACCESS notice here:
     * nothing is bound yet, the member device list stays empty until the first assign. */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public String createMemberSubject(long tenant,long member,Long hub,String name) {
        if(member<=0) throw new ServiceException(400,"会员编号无效");
        if(hub!=null) {
            if(hub<=0) throw new ServiceException(400,"主控设备ID无效");
            if(iot.snapshots(key(),List.of(hub),tenant).getCheckedData().isEmpty()) throw new ServiceException(404,"主控设备不存在");
        }
        String subjectId=repo.createMemberSubject(tenant,member,name,hub);
        repo.grant(tenant,subjectId,member,true,"OWNER");
        return subjectId;
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard rename (10_ design §4.1 follow-up): admin renames a
     * subject; duplicate-name check stays scoped to the owner in the repository. */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void renameSubject(long tenant,String subject,String name) {
        if(name==null || name.isBlank()) throw new ServiceException(400,"守护名称不能为空");
        String trimmed=name.trim();
        if(trimmed.length()>64) throw new ServiceException(400,"守护名称过长（最多64字）");
        repo.renameSubject(tenant,subject,trimmed);
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard update-hub (10_ design §4.1 follow-up): admin changes
     * a subject's control-hub; the new hub is validated via the IoT API (same rule as createMemberSubject),
     * bound rows cascade in the repository, and the ACCESS notice refreshes App-side visibility. */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void updateSubjectHub(long tenant,String subject,Long hub) {
        if(hub!=null) {
            if(hub<=0) throw new ServiceException(400,"主控设备ID无效");
            if(iot.snapshots(key(),List.of(hub),tenant).getCheckedData().isEmpty()) throw new ServiceException(404,"主控设备不存在");
        }
        repo.updateSubjectHub(tenant,subject,hub);
        // Bound devices move with the hub; the App reconciles its authorized set on the next pull.
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard unbind: an ACTIVE quick-check session blocks unbind
     * (its physical command may still be in flight); finished sessions keep their rows — old reports
     * stay readable and are simply not inherited on re-bind (owned() rule). */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void unassign(long tenant,long device,String subject) {
        if(repo.activeSession(tenant,device)) throw new ServiceException(409,"设备有进行中的检测，请先结束或等待完成后再解绑");
        repo.unassign(tenant,device,subject);
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard devices page (10_ design §4.1). 2026-11-14 source change:
     * rows are now the subject's BOUND devices (guard_subject_device rows + IoT snapshots) — the exact view
     * member-guard embeds and the App shows; the previous hub-scope page (snapshotsByHub + bound flags)
     * listed the whole household, which is NOT what the member sees. Paging stays in-memory; bound is kept
     * (always true) so admin front-ends keep rendering. hubDeviceId is still resolved (subject row, falling
     * back to the newest binding-row hub for App-created subjects) for the header display. Admin binds new
     * devices via assign() (hand-typed id dialog); unbind via unassign(). IoT stays the only iot_device reader. */
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public Map<String,Object> subjectDevices(long tenant,String subject,int page,int size) {
        page(page,size);
        var row=repo.subjectRow(tenant,subject);
        Object hub=row.get("hub_device_id");
        if(hub==null) hub=repo.bindingHub(tenant,subject);
        var bindings=repo.subjectDevices(tenant,List.of(subject));
        var ids=bindings.stream().map(x->((Number)x.get("device_id")).longValue()).distinct().toList();
        var snapshots=ids.isEmpty()?List.<IotGuardDeviceSnapshot>of():iot.snapshots(key(),ids,tenant).getCheckedData();
        var byId=new HashMap<String,IotGuardDeviceSnapshot>();
        snapshots.forEach(x->byId.put(x.deviceId(),x));
        int from=Math.min((page-1)*size,bindings.size());
        int to=Math.min(from+size,bindings.size());
        var list=new ArrayList<Map<String,Object>>();
        for(var b:bindings.subList(from,to)) {
            var snap=byId.get(b.get("device_id").toString());
            var item=new LinkedHashMap<String,Object>();
            item.put("deviceId",b.get("device_id").toString());
            item.put("deviceName",snap==null?"设备已删除":snap.name());
            item.put("deviceType",snap==null?null:snap.deviceType());
            item.put("state",snap==null?null:snap.state());
            item.put("serialNo",snap==null?null:snap.serialNo());
            item.put("bound",true);
            list.add(item);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("list",list);
        result.put("total",(long)bindings.size());
        result.put("hubDeviceId",hub==null?null:((Number)hub).longValue());
        return result;
    }
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public String createSubject(long tenant,String name) { return repo.createSubject(tenant,name); }
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public List<Map<String,Object>> subjects(long tenant) { return repo.subjects(tenant); }
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void grant(long tenant,String subject,long member,boolean enabled) { grant(tenant,subject,member,enabled,null); }
    @org.springframework.security.access.prepost.PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
    public void grant(long tenant,String subject,long member,boolean enabled,String role) {
        repo.grant(tenant,subject,member,enabled,role);
        // Repository transaction committed before notification. Pub/Sub is only an invalidation hint.
        realtimeRedis.convertAndSend(GuardRealtimeSocket.ACCESS,"changed");
    }
    static Map<String,Object> view(Map<String,Object> row) {
        var result=new LinkedHashMap<String,Object>();
        Map.of("id","sessionId","device_id","deviceId","serial_no","serialNo","report_id","reportId",
               "start_status","startStatus","report_status","reportStatus","lifecycle_status","lifecycleStatus",
               "version","version","last_error","lastError").forEach((sql,json)->result.put(json,row.get(sql)));
        result.put("deviceId",row.get("device_id").toString());
        for(var pair:Map.of("notice_received_at","noticeReceivedAt","report_ready_at","reportReadyAt","create_time","createdAt").entrySet()) {
            result.put(pair.getValue(),toEpochMilli(row.get(pair.getKey())));
        }
        String display=row.get("report_status").toString();
        if("WAITING_NOTICE".equals(display)) {
            if("START_UNKNOWN".equals(row.get("start_status"))) display="START_UNKNOWN";
            else if("STARTING".equals(row.get("start_status"))) display="STARTING";
            else if("STOPPED".equals(row.get("lifecycle_status"))) display="STOPPED";
            else if("RECONCILIATION_REQUIRED".equals(row.get("lifecycle_status"))) display="RECONCILIATION_REQUIRED";
        }
        result.put("displayState",display);return result;
    }
    /** MySQL 驱动 8.x 的 DATETIME 列经 JdbcTemplate.queryForList 读出为 LocalDateTime（非 Timestamp），
     * 统一按系统时区转 epoch 毫秒，兼容 LocalDateTime/Date(含 Timestamp)/Instant。 */
    private static Long toEpochMilli(Object value) {
        if(value==null) return null;
        if(value instanceof java.time.LocalDateTime ldt) return ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        if(value instanceof Date d) return d.getTime();
        if(value instanceof java.time.Instant i) return i.toEpochMilli();
        throw new ServiceException(500,"未知的时间类型: "+value.getClass().getName());
    }
}
