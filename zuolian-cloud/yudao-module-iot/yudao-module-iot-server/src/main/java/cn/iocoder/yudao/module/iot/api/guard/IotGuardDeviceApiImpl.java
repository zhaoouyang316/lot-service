package cn.iocoder.yudao.module.iot.api.guard;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.service.device.property.IotDevicePropertyService;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyMonitoringService;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.RestController;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.util.*;

/** [IOT-DEPLOY] owner=IoT; modes=integrated,standalone. Tenant-scoped reads and
 * exact-report commands only. Shared service key required even on local calls.
 * Normal devices keep existing state rules; capability is restricted to the known adapter.
 * 2026-11-07 snapshot adds templateKey (IotThirdPartyModelTemplateEnum name) resolved with the
 * same "sync model" rules the admin picks use, so the app renders per-template cards (10 design
 * §5.1/K4) and follows template changes without new API fields.
 */
@RestController
public class IotGuardDeviceApiImpl implements IotGuardDeviceApi {
    @Resource private IotDeviceMapper devices;
    @Resource private IotDevicePropertyService properties;
    @Resource private IotThirdPartyMonitoringService monitoring;
    @Resource private cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper productMapper;
    @Resource private cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyProductSupport thirdPartyProducts;
    @Resource private cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartySubscriptionService subscriptions;
    @Resource private Environment environment;
    private void verify(String key,Long tenant) {
        String expected=environment.getProperty("yudao.iot.guard-service-key", "");
        if(expected.length()<32 || key==null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),key.getBytes(StandardCharsets.UTF_8)))
            throw new ServiceException(403,"服务调用未授权");
        if(tenant==null || tenant<=0 || (TenantContextHolder.getTenantId()!=null && !Objects.equals(tenant,TenantContextHolder.getTenantId()))) throw new ServiceException(403,"租户不匹配");
    }
    /** [IOT-DEPLOY] Persist configuration inside IoT; collector alone owns the MQTT session. */
    @Override @PermitAll
    public CommonResult<Subscription> ensureSubscription(String key,Long deviceId,Long tenant) {
        verify(key,tenant);
        if(deviceId==null || deviceId<=0) throw new ServiceException(400,"设备ID无效");
        return cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,
                ()->CommonResult.success(subscriptions.ensure(deviceId)));
    }
    @Override @PermitAll
    public CommonResult<List<IotGuardDeviceSnapshot>> snapshots(String key,List<Long> ids,Long tenant) {
        verify(key,tenant);
        return cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,()->snapshotsInTenant(ids));
    }
    private CommonResult<List<IotGuardDeviceSnapshot>> snapshotsInTenant(List<Long> ids) {
        if(ids==null || ids.size()>100 || ids.stream().anyMatch(x->x==null || x<=0)) throw new ServiceException(400,"设备批量上限100");
        if(ids.isEmpty()) return CommonResult.success(List.of());
        var kept=new ArrayList<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO>();
        for(var d:devices.selectByIds(ids)) {
            // Defense in depth even if a caller changes tenant interceptor configuration.
            if(!Objects.equals(d.getTenantId(),TenantContextHolder.getRequiredTenantId())) continue;
            kept.add(d);
        }
        return CommonResult.success(buildSnapshots(kept));
    }
    @Override @PermitAll
    public CommonResult<List<IotGuardDeviceSnapshot>> snapshotsBySerial(String key,List<String> serials,Long tenant) {
        verify(key,tenant);
        return cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,()->serialsInTenant(serials));
    }
    private CommonResult<List<IotGuardDeviceSnapshot>> serialsInTenant(List<String> serials) {
        if(serials==null || serials.size()>100 || serials.stream().anyMatch(x->x==null || x.isBlank() || x.length()>64)) throw new ServiceException(400,"设备编号格式无效");
        var normalized=serials.stream().map(String::trim).distinct().toList();
        var kept=new ArrayList<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO>();
        for(var d:devices.selectListBySerials(normalized)) {
            // Defense in depth even if a caller changes tenant interceptor configuration.
            if(!Objects.equals(d.getTenantId(),TenantContextHolder.getRequiredTenantId())) continue;
            kept.add(d);
        }
        // [IOT-DEPLOY] 2026-11-17 serial_number 通道（用户规则：及时优/云帆/维森/中物云及新接入设备按机身 S/N
        // 标签号查询；仅对上方原链路未命中的 serials 补充匹配，原 external_device_id/device_name 优先级不变）。
        var hitExternals=new HashSet<String>();
        var hitNames=new HashSet<String>();
        for(var d:kept) {
            if(d.getExternalDeviceId()!=null && !d.getExternalDeviceId().isBlank()) hitExternals.add(d.getExternalDeviceId());
            else if(d.getDeviceName()!=null) hitNames.add(d.getDeviceName());
        }
        var remaining=normalized.stream()
                .filter(s->!hitExternals.contains(s) && !hitNames.contains(s)).toList();
        if(!remaining.isEmpty()) {
            var seenIds=new HashSet<Long>();
            for(var d:kept) seenIds.add(d.getId());
            for(var d:devices.selectListByVendorSerials(remaining,vendorProductIds())) {
                if(!Objects.equals(d.getTenantId(),TenantContextHolder.getRequiredTenantId())) continue;
                if(seenIds.add(d.getId())) kept.add(d);
            }
        }
        return CommonResult.success(buildSnapshots(kept));
    }
    /** [IOT-DEPLOY] 2026-11-17 serial_number 通道的厂商产品集合：直连厂商 weisensing/yunfan
     * + 全部 deviceType=3 三方产品（中物云/及时优/后续新接入）。附加只读查询；空集合安全关闭该通道。 */
    private Set<Long> vendorProductIds() {
        return productMapper.selectList(new LambdaQueryWrapperX<cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO>()
                .in(cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO::getDeviceType,3)
                .or().in(cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO::getProtocolType,List.of("weisensing","yunfan")))
                .stream().map(cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO::getId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
    }
    /** [IOT-DEPLOY] 2026-11-10 control-hub self-identity (11 design §2/D14): tenant-recovering lookup,
    * so it skips the tenant comparison of verify() on purpose — verifyKeyOnly keeps the service-key
    * gate. executeIgnore searches device_name across tenants (device_name is the XXSH namespace);
    * only guardHub-product devices may act as hubs, and a duplicated device_name is a data fault, not
    * an auth bypass (500). Idempotent read; no side effects. */
    private void verifyKeyOnly(String key) {
        String expected=environment.getProperty("yudao.iot.guard-service-key", "");
        if(expected.length()<32 || key==null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),key.getBytes(StandardCharsets.UTF_8)))
            throw new ServiceException(403,"服务调用未授权");
    }
    @Override @PermitAll
    public CommonResult<IotGuardDeviceApi.HubIdentity> hubIdentity(String key,IotGuardDeviceApi.HubQuery query) {
        verifyKeyOnly(key);
        return CommonResult.success(cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.executeIgnore(()->hubByName(query)));
    }
    private IotGuardDeviceApi.HubIdentity hubByName(IotGuardDeviceApi.HubQuery query) {
        String name=query==null?null:query.deviceName();
        if(name==null || name.isBlank()) throw new ServiceException(400,"主控设备编号格式无效");
        name=name.trim();
        if(name.length()>64 || !name.matches("[A-Za-z0-9_.:-]+")) throw new ServiceException(400,"主控设备编号格式无效");
        var rows=devices.selectList(new LambdaQueryWrapperX<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO>()
            .eq(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getDeviceName,name));
        if(rows.isEmpty()) throw new ServiceException(401,"主控设备未建档");
        if(rows.size()>1) throw new ServiceException(500,"主控设备编号冲突，请联系管理员");
        var d=rows.get(0);
        var p=d.getProductId()==null?null:productMapper.selectById(d.getProductId());
        if(p==null || !"guardHub".equals(p.getProductKey())) throw new ServiceException(403,"设备不是守护主控");
        return new IotGuardDeviceApi.HubIdentity(d.getId(),d.getTenantId(),name);
    }
    @Override @PermitAll
    public CommonResult<IotGuardDeviceApi.HubIdentity> hubIdentityById(String key,Long deviceId,Long tenant) {
        verify(key,tenant);
        return CommonResult.success(cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,()->hubById(deviceId)));
    }
    /** [IOT-DEPLOY] 2026-11-14 bind-flow hub detection: unlike hubByName (cross-tenant by deviceName),
     * this is a tenant-scoped product check by device id; null data = not a hub (normal-device path). */
    private IotGuardDeviceApi.HubIdentity hubById(Long deviceId) {
        if(deviceId==null || deviceId<=0) throw new ServiceException(400,"设备ID无效");
        var d=devices.selectById(deviceId);
        if(d==null || !Objects.equals(d.getTenantId(),TenantContextHolder.getRequiredTenantId())) return null;
        var p=d.getProductId()==null?null:productMapper.selectById(d.getProductId());
        if(p==null || !"guardHub".equals(p.getProductKey())) return null;
        return new IotGuardDeviceApi.HubIdentity(d.getId(),d.getTenantId(),d.getDeviceName());
    }
    /** [IOT-DEPLOY] 2026-11-15 admin bind-flow device fuzzy search (user rule: 输入后下拉回显候选)：
     * tenant-scoped read-only LIKE over external_device_id/device_name/nickname. %/_ wildcards are
     * stripped server-side (no LIKE injection), results capped (default 10, max 20), empty keyword
     * returns an empty list (never 4xx — the dropdown just clears). */
    @Override @PermitAll
    public CommonResult<List<IotGuardDeviceApi.DeviceBrief>> searchDevices(String key,IotGuardDeviceApi.KeywordQuery query,Long tenant) {
        verify(key,tenant);
        return CommonResult.success(cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,()->searchInTenant(query)));
    }
    private List<IotGuardDeviceApi.DeviceBrief> searchInTenant(IotGuardDeviceApi.KeywordQuery query) {
        String kw=query==null||query.keyword()==null?null:query.keyword().trim();
        if(kw==null || kw.isEmpty()) return List.of();
        if(kw.length()>64) throw new ServiceException(400,"搜索关键字过长（最多64字）");
        int limit=query.limit()==null?10:Math.min(Math.max(query.limit(),1),20);
        // Strip LIKE wildcards so user input is matched literally, never as a pattern.
        String literal=kw.replaceAll("[%_\\\\]","");
        if(literal.isEmpty()) return List.of();
        var rows=devices.selectList(new LambdaQueryWrapperX<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO>()
            .like(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getExternalDeviceId,literal)
            .or().like(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getDeviceName,literal)
            .or().like(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getNickname,literal)
            .orderByDesc(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getId)
            .last("LIMIT "+limit));
        var kept=new ArrayList<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO>();
        for(var d:rows) {
            // Defense in depth even if a caller changes tenant interceptor configuration.
            if(!Objects.equals(d.getTenantId(),TenantContextHolder.getRequiredTenantId())) continue;
            kept.add(d);
        }
        return toBriefs(kept);
    }
    private List<IotGuardDeviceApi.DeviceBrief> toBriefs(List<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO> ds) {
        var productIds=ds.stream().map(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getProductId)
                .filter(Objects::nonNull).distinct().toList();
        var byProduct=new HashMap<Long,cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO>();
        if(!productIds.isEmpty()) for(var p:productMapper.selectByIds(productIds)) byProduct.put(p.getId(),p);
        var result=new ArrayList<IotGuardDeviceApi.DeviceBrief>();
        for(var d:ds) {
            String serial=d.getExternalDeviceId()==null || d.getExternalDeviceId().isBlank()?d.getDeviceName():d.getExternalDeviceId();
            result.add(new IotGuardDeviceApi.DeviceBrief(d.getId().toString(),
                d.getNickname()==null || d.getNickname().isBlank()?d.getDeviceName():d.getNickname(),
                serial,d.getDeviceType(),templateKey(d,byProduct)));
        }
        return result;
    }
    /** [IOT-DEPLOY] templateKey resolution mirrors the admin "sync model" pick (product
     * third_party_model_template first, category-name fallback); null -> app fallback card. */
    private List<IotGuardDeviceSnapshot> buildSnapshots(List<cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO> ds) {
        var productIds=ds.stream().map(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO::getProductId)
                .filter(Objects::nonNull).distinct().toList();
        var byProduct=new HashMap<Long,cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO>();
        if(!productIds.isEmpty()) for(var p:productMapper.selectByIds(productIds)) byProduct.put(p.getId(),p);
        var result=new ArrayList<IotGuardDeviceSnapshot>();
        for(var d:ds) result.add(buildSnapshot(d,byProduct));
        return result;
    }
    private String templateKey(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO d,Map<Long,cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO> byProduct) {
        // [IOT-DEPLOY] 2026-11-14 云帆 FDV6-W additive 分支（方案②，00 §4.4 / 05 §3.1，唯一共享触点）：
        // deviceType=0 + protocolType=yunfan → FALL_DETECTOR_FDV6W；其他直连/维森设备仍返回 null，
        // deviceType=3 中物云路径完全不变（IOT-18 隔离）。云帆不经 thirdPartyProducts.modelFor（其仅 deviceType=3）。
        var yp=byProduct.get(d.getProductId());
        if(Objects.equals(d.getDeviceType(),0) && yp!=null && "yunfan".equals(yp.getProtocolType()))
            return cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.name();
        if(!Objects.equals(d.getDeviceType(),3)) return null;
        var p=byProduct.get(d.getProductId());
        if(p==null) return null;
        try { return thirdPartyProducts.modelFor(p).name(); }
        catch(ServiceException ex) { /* Template not picked / category gone -> fallback card. */ }
        return null;
    }
    private IotGuardDeviceSnapshot buildSnapshot(cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO d,Map<Long,cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO> byProduct) {
        var values=new LinkedHashMap<String,IotGuardDeviceSnapshot.Metric>();
        var latest=properties.getLatestDeviceProperties(d.getId());
        // [IOT-DEPLOY] 2026-11-24 云帆 FDV6-W additive 分支（小程序展示设计 00 §4 B1）：
        // deviceType=0 + protocolType=yunfan 时 metrics 放行模板【上报字段集】9 字段
        // （IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.reportIdentifiers() 单一事实源，
        // 与物模型/TD 列同源）；枚举值透传由小程序按模板翻译中文（unit 空）。
        // 中物云白名单与单位映射完全不变（IOT-18 隔离）。
        var productMeta=byProduct.get(d.getProductId());
        boolean yunfan=Objects.equals(d.getDeviceType(),0)&&productMeta!=null&&"yunfan".equals(productMeta.getProtocolType());
        // [IOT-DEPLOY] 2026-12-02 维森 additive 分支（小程序设备详情数据补全，用户规则：维森设备该展示的都展示）：
        // deviceType=3 + protocolType=weisensing → metrics 放行维森体征键集（isBed/liquid/temperature +
        // heartRate/breathRate/bodyMontion，与物模型/TD 列同源）；体温单位 °C，枚举值透传由小程序翻译。
        // 中物云白名单与云帆字段集完全不变（IOT-18 隔离）；维森不经 thirdPartyProducts.modelFor。
        boolean weisensing=Objects.equals(d.getDeviceType(),3)&&productMeta!=null&&"weisensing".equals(productMeta.getProtocolType());
        if(latest!=null) latest.forEach((name,p)-> {
            if(metricAllowed(name,yunfan,weisensing))
                values.put(name,metricOf(name,p,yunfan,weisensing));
        });
        boolean supported=false;
        Map<String,String> state=Map.of();
        if(Objects.equals(d.getDeviceType(),3)) {
            try { state=monitoring.status(d.getId()); supported=monitoring.supportsQuickCheck(d.getId()); }
            catch(ServiceException ex) { /* Unconfigured third-party devices remain visible without commands. */ }
        }
        String serial=d.getExternalDeviceId();
        if(serial==null || serial.isBlank()) serial=d.getDeviceName();
        var product=byProduct.get(d.getProductId());
        return new IotGuardDeviceSnapshot(d.getId().toString(),
            d.getNickname()==null || d.getNickname().isBlank()?d.getDeviceName():d.getNickname(),d.getDeviceType(),d.getState(),
            d.getProductId().toString(),d.getGatewayId()==null?null:d.getGatewayId().toString(),serial,supported,values,state,
            templateKey(d,byProduct),product==null?null:product.getProtocolType());
    }

    // ---------- metrics 白名单（云帆 additive，IOT-18；中物云键集与原实现一致） ----------

    /** 中物云体征键集（原内联白名单提取，行为不变）. */
    private static final Set<String> DEFAULT_METRIC_KEYS =
            Set.of("heartRate","breathRate","bodyMontion","progress","inBed","vendorState");
    /** 云帆 FDV6-W 上报字段集（模板单一事实源，与物模型/TD 列同源，9 字段）. */
    private static final Set<String> YUNFAN_METRIC_KEYS =
            cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.reportIdentifiers();
    /** 维森体征键集（2026-12-02 additive，与物模型/TD 列同源：0x04/0x07 上报字段；
     * call/sos 为告警脉冲不入 metrics，告警走实时 alarm 事件与告警记录）. */
    private static final Set<String> WEISENSING_METRIC_KEYS =
            Set.of("heartRate","breathRate","bodyMontion","isBed","liquid","temperature");

    /** metrics 放行判定（两参兼容重载，存量测试/调用不变）. */
    static boolean metricAllowed(String name, boolean yunfan) {
        return metricAllowed(name, yunfan, false);
    }

    /** metrics 放行判定：云帆走上报字段集，维森走维森体征键集，其他设备走中物云键集（互不交叉，IOT-18）. */
    static boolean metricAllowed(String name, boolean yunfan, boolean weisensing) {
        if(yunfan) return YUNFAN_METRIC_KEYS.contains(name);
        if(weisensing) return WEISENSING_METRIC_KEYS.contains(name);
        return DEFAULT_METRIC_KEYS.contains(name);
    }

    /** Metric 组装（两参兼容重载）. */
    static IotGuardDeviceSnapshot.Metric metricOf(String name,
            cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDevicePropertyDO p, boolean yunfan) {
        return metricOf(name, p, yunfan, false);
    }

    /** Metric 组装：时间戳转 epoch 毫秒；单位映射——云帆全空（小程序按模板翻译），
     * 维森体温 °C（其余同心率/呼吸沿用 bpm/次/分），中物云沿用 bpm/次/分/%. */
    static IotGuardDeviceSnapshot.Metric metricOf(String name,
            cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDevicePropertyDO p, boolean yunfan, boolean weisensing) {
        String unit=yunfan?"":"heartRate".equals(name)?"bpm":"breathRate".equals(name)?"次/分"
                :"progress".equals(name)?"%":(weisensing&&"temperature".equals(name))?"°C":"";
        return new IotGuardDeviceSnapshot.Metric(p.getValue(),
                p.getUpdateTime()==null?null:
                        p.getUpdateTime().atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
                unit);
    }
    @Override @PermitAll
    public CommonResult<Map<String,String>> command(String key,Command cmd,Long tenant) {
        verify(key,tenant);
        return cn.iocoder.yudao.framework.tenant.core.util.TenantUtils.execute(tenant,()->commandInTenant(cmd));
    }
    private CommonResult<Map<String,String>> commandInTenant(Command cmd) {
        if(cmd==null || cmd.deviceId()==null || cmd.reportId()==null || !cmd.reportId().matches("[A-Za-z0-9_.:-]{1,31}"))
            throw new ServiceException(400,"检测参数错误");
        var device=devices.selectById(cmd.deviceId());
        if(device==null || !Objects.equals(device.getTenantId(),TenantContextHolder.getRequiredTenantId())) throw new ServiceException(404,"设备不存在");
        String serial=device.getExternalDeviceId()==null || device.getExternalDeviceId().isBlank()?device.getDeviceName():device.getExternalDeviceId();
        if(!Objects.equals(serial,cmd.serialNo())) throw new ServiceException(409,"设备编号已变更，请重新检查授权");
        if("ack-report".equals(cmd.action())) return CommonResult.success(monitoring.acknowledgeReport(cmd.deviceId(),cmd.reportId()));
        return CommonResult.success(monitoring.executeForReport(cmd.deviceId(),cmd.action(),cmd.reportId()));
    }
}
