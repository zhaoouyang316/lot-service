package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyScopeDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotJsyScopeMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;
import cn.iocoder.yudao.module.iot.framework.jsy.config.JsyProperties;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartySecretCodec;
import cn.iocoder.yudao.module.iot.service.thirdparty.jsy.JsyOpenApiClient.JsyApiException;
import cn.iocoder.yudao.module.iot.service.thirdparty.jsy.JsyOpenApiClient.SubscriptionInfo;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * [IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: JsyOpenApiClient（出站签名调用）、连接表/scope 表/设备表（IoT 自有表）、SecretCodec（仅解密使用，不落日志）；不依赖 guard/system server 实现
 * config: yudao.iot.jsy.subscription.*（对账周期/开关）、yudao.iot.jsy.callback.public-base-url（Q14 公网入口；空则不创建订阅并持续提醒）
 * state: subscriptionId 外置连接表（IOT-12）；scope 映射外置 iot_jsy_scope；对账 Redis 租约 iot:jsy:lease:reconcile（IOT-13，独立于中物云采集器租约键）
 * idempotency: 订阅调用失败不阻断设备登记（登记成功即入库，订阅由对账补齐）；scope/add 重复返回 1003 视为已存在；对账缺失补 add、多余只告警不自动删（防误删，设计稿 §6.4）
 * failure: 429/网络/401 均不在本层重试（客户端仅对 429 退避）；副作用调用由对账任务收敛；cancel-all 被对方执行时仅告警人工重建，不自动重建（防误订阅）
 * verification: 签名与信封解析有单测；订阅同步真实链路待 P2 联调（Q14 入口 + IP 白名单就绪前，本服务调用会失败并记日志——属预期待联调状态，不得写成已联调）
 *
 * 及时优订阅同步（设计稿 §6.4）：连接创建/启用 → subscription/create；设备登记/删除 → scope/add/remove；定时对账（默认 1h）。
 * 钩子提交均为事务提交后异步执行，不阻断业务主流程（IOT-14）。
 */
@Component
@ConditionalOnProperty(prefix = "yudao.iot.jsy", name = "enabled", havingValue = "true")
public class JsySubscriptionSyncService {

    private static final Logger log = LoggerFactory.getLogger(JsySubscriptionSyncService.class);

    /** 两类事件都订（Q5 定案）。 */
    private static final List<String> EVENT_TYPES = List.of("TRAINING", "BP_HR");

    @Resource private JsyOpenApiClient client;
    @Resource private IotThirdPartyConnectionMapper connections;
    @Resource private IotJsyScopeMapper scopes;
    @Resource private IotDeviceMapper devices;
    @Resource private IotProductMapper products;
    @Resource private IotThirdPartySecretCodec secrets;
    @Resource private StringRedisTemplate redis;
    @Resource private JsyProperties properties;

    private ScheduledExecutorService executor;

    @PostConstruct
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "iot-jsy-subscription-sync");
            t.setDaemon(true);
            return t;
        });
        if (properties.getSubscription().isEnabled()) {
            long interval = Math.max(60, properties.getSubscription().getReconcileIntervalSeconds());
            executor.scheduleWithFixedDelay(this::reconcileSafely, interval, interval, TimeUnit.SECONDS);
            log.info("[及时优订阅同步] 启动对账周期={}s", interval);
        }
    }

    @PreDestroy
    public void stop() {
        if (executor != null) executor.shutdownNow();
    }

    // ==================== 钩子入口（业务服务调用，事务提交后异步执行） ====================

    /** 连接保存后：新增 → 创建订阅；更新 → 更新回调配置（或补建缺失订阅）。 */
    public void submitConnectionSaved(Long connectionId, boolean created) {
        afterCommit(() -> executor.submit(() -> runInTenant(connectionId, created
                ? this::syncConnectionCreated : this::syncConnectionUpdated)));
    }

    /**
     * 连接删除前调用（此时凭据仍在库中，传入完整快照）：事务提交后取消订阅（对方逻辑删除，历史日志保留）。
     * 取消失败仅告警——订阅停用会被对账发现并提示人工处理。
     */
    public void submitConnectionDeleted(IotThirdPartyConnectionDO snapshot) {
        if (snapshot == null || snapshot.getSubscriptionId() == null) return;
        long subscriptionId = snapshot.getSubscriptionId();
        afterCommit(() -> executor.submit(() -> {
            try {
                client.subscriptionCancel(snapshot, subscriptionId);
                log.info("[及时优订阅已取消] connection={} subscription={}", snapshot.getId(), subscriptionId);
            } catch (JsyApiException failure) {
                log.warn("[及时优订阅取消失败] connection={} subscription={} code={} msg={}（请人工在对方平台确认）",
                        snapshot.getId(), subscriptionId, failure.code, failure.getMessage());
            }
        }));
    }

    /** 设备登记/更新后：scope/add（新旧连接或 SN 变化时先移除旧 scope）。 */
    public void submitDeviceSaved(IotDeviceDO device, Long oldConnectionId, String oldExternalId) {
        if (device.getThirdPartyConnectionId() == null || device.getExternalDeviceId() == null) return;
        afterCommit(() -> executor.submit(() -> {
            Long tenant = device.getTenantId();
            if (oldConnectionId != null && !oldConnectionId.equals(device.getThirdPartyConnectionId())) {
                removeScopesFor(oldConnectionId, tenant, device.getId(), oldExternalId);
            }
            TenantUtils.execute(tenant, () -> addScopesFor(device));
        }));
    }

    /** 设备删除后：scope/remove（失败留待对账告警，不自动删对方 scope 之外的东西）。 */
    public void submitDeviceDeleted(IotDeviceDO device) {
        if (device.getThirdPartyConnectionId() == null) return;
        afterCommit(() -> executor.submit(() ->
                removeScopesFor(device.getThirdPartyConnectionId(), device.getTenantId(),
                        device.getId(), device.getExternalDeviceId())));
    }

    // ==================== 核心同步逻辑（executor 线程内执行） ====================

    private void syncConnectionCreated(IotThirdPartyConnectionDO config) {
        if (config.getSubscriptionId() != null) return;
        String callbackUrl = callbackUrl(config);
        if (callbackUrl == null) {
            log.warn("[及时优订阅未创建] connection={} 缺少公网回调入口配置 yudao.iot.jsy.callback.public-base-url（Q14），待配置后由对账补建",
                    config.getId());
            return;
        }
        List<String> sns = registeredDeviceSns(config.getId());
        String secretKey = config.getCallbackSecretEncrypted() == null
                ? null : secrets.decrypt(config.getCallbackSecretEncrypted());
        if (secretKey == null || secretKey.isBlank()) {
            log.warn("[及时优订阅未创建] connection={} 缺少回调验签密钥", config.getId());
            return;
        }
        try {
            long subscriptionId = client.subscriptionCreate(config, callbackUrl, secretKey, null, null, sns);
            IotThirdPartyConnectionDO update = new IotThirdPartyConnectionDO();
            update.setId(config.getId());
            update.setSubscriptionId(subscriptionId);
            connections.updateById(update);
            refreshScopeIds(config, subscriptionId);
            log.info("[及时优订阅已创建] connection={} subscription={} scopes={}台", config.getId(), subscriptionId, sns.size());
        } catch (JsyApiException failure) {
            log.warn("[及时优订阅创建失败] connection={} code={} msg={}（对账任务将重试）",
                    config.getId(), failure.code, failure.getMessage());
        }
    }

    private void syncConnectionUpdated(IotThirdPartyConnectionDO config) {
        if (config.getSubscriptionId() == null) {
            syncConnectionCreated(config);
            return;
        }
        try {
            client.subscriptionUpdate(config, config.getSubscriptionId(), callbackUrl(config), null, null, null);
        } catch (JsyApiException failure) {
            log.warn("[及时优订阅更新失败] connection={} code={} msg={}",
                    config.getId(), failure.code, failure.getMessage());
        }
    }

    private void addScopesFor(IotDeviceDO device) {
        IotThirdPartyConnectionDO config = connections.selectById(device.getThirdPartyConnectionId());
        if (config == null || !"jsy".equals(config.getAdapterType()) || config.getSubscriptionId() == null) return;
        try {
            client.subscriptionScopeAdd(config, config.getSubscriptionId(), List.of(device.getExternalDeviceId()));
        } catch (JsyApiException failure) {
            if (failure.code != 1003) { // 1003=范围已存在，视为成功
                log.warn("[及时优scope新增失败] connection={} device={} code={} msg={}（对账补齐）",
                        config.getId(), device.getExternalDeviceId(), failure.code, failure.getMessage());
                return;
            }
        }
        refreshScopeIds(config, config.getSubscriptionId());
    }

    private void removeScopesFor(Long connectionId, Long tenantId, Long deviceId, String externalId) {
        if (externalId == null) return;
        TenantUtils.execute(tenantId, () -> {
            List<IotJsyScopeDO> rows = scopes.selectByDevice(deviceId);
            if (rows.isEmpty()) return; // 从未同步过，对方也不该有（若有，对账会告警）
            IotThirdPartyConnectionDO config = connections.selectById(connectionId);
            if (config == null || config.getSubscriptionId() == null) {
                scopes.deleteBatchIds(rows.stream().map(IotJsyScopeDO::getId).toList());
                return;
            }
            List<Long> scopeIds = rows.stream().map(IotJsyScopeDO::getScopeId).filter(Objects::nonNull).toList();
            if (!scopeIds.isEmpty()) {
                try {
                    client.subscriptionScopeRemove(config, config.getSubscriptionId(), scopeIds);
                } catch (JsyApiException failure) {
                    log.warn("[及时优scope移除失败] connection={} device={} code={} msg={}（留待对账告警，防误删）",
                            connectionId, externalId, failure.code, failure.getMessage());
                    return;
                }
            }
            scopes.deleteBatchIds(rows.stream().map(IotJsyScopeDO::getId).toList());
            log.info("[及时优scope已移除] connection={} device={} scopes={}", connectionId, externalId, scopeIds);
        });
    }

    /**
     * 对账（默认 1h，Redis 租约单一执行权，IOT-13）：
     * ① 无 subscriptionId → 补建订阅；② 远端缺 scope → 补 add；③ 远端多 scope（本地无设备）→ 告警不自动删；
     * ④ 订阅被停用/不存在（含被 cancel-all）→ 告警人工重建；⑤ 同步远端 scopeId 到本地表。
     */
    public void reconcileSafely() {
        try {
            reconcile();
        } catch (Exception failure) {
            log.warn("[及时优对账异常] {}", failure.getMessage());
        }
    }

    void reconcile() {
        String leaseKey = "iot:jsy:lease:reconcile";
        String owner = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(leaseKey, owner,
                Duration.ofSeconds(Math.max(120, properties.getSubscription().getReconcileIntervalSeconds()))))) {
            return; // 其他实例持有租约（IOT-13）
        }
        try {
            // 后台线程无租户上下文：跨租户查连接，逐连接按其 tenantId 恢复上下文执行对账。
            List<IotThirdPartyConnectionDO> configs = TenantUtils.executeIgnore(() -> connections.selectList(
                    new LambdaQueryWrapper<IotThirdPartyConnectionDO>()
                            .eq(IotThirdPartyConnectionDO::getAdapterType, "jsy")));
            for (IotThirdPartyConnectionDO config : configs) {
                TenantUtils.execute(config.getTenantId(), () -> reconcileConnection(config));
            }
        } finally {
            if (owner.equals(redis.opsForValue().get(leaseKey))) redis.delete(leaseKey);
        }
    }

    private void reconcileConnection(IotThirdPartyConnectionDO config) {
        if (config.getSubscriptionId() == null) {
            syncConnectionCreated(config);
            return;
        }
        List<SubscriptionInfo> subscriptions = new ArrayList<>();
        try {
            // 分页拉全量订阅（单应用通常 1 条；pageSize 上限按 v1.1 惯例 100）
            for (int pageNo = 1; pageNo <= 50; pageNo++) {
                List<SubscriptionInfo> page = client.subscriptionList(config, pageNo, 100);
                subscriptions.addAll(page);
                if (page.size() < 100) break;
            }
        } catch (JsyApiException failure) {
            log.warn("[及时优对账拉取失败] connection={} code={} msg={}",
                    config.getId(), failure.code, failure.getMessage());
            return;
        }
        SubscriptionInfo current = subscriptions.stream()
                .filter(s -> s.id() == config.getSubscriptionId()).findFirst().orElse(null);
        if (current == null) {
            log.warn("[及时优订阅不存在或已被取消] connection={} subscription={}（可能被 cancel-all/停用），请人工确认后重建，不自动重建",
                    config.getId(), config.getSubscriptionId());
            return;
        }
        if (current.status() != 1) {
            log.warn("[及时优订阅已停用] connection={} subscription={} status={}，请人工确认",
                    config.getId(), config.getSubscriptionId(), current.status());
            return;
        }
        // 远端 scope：scopeValue+eventType → scopeId
        Map<String, Long> remote = new HashMap<>();
        for (SubscriptionInfo s : subscriptions) {
            for (var scope : s.scopes()) {
                remote.put(scope.scopeValue() + "|" + scope.eventType(), scope.id());
            }
        }
        // 本地期望：该连接下全部三方设备 × 两类事件（按产品绑定解析，见 boundDevices 注释）
        List<IotDeviceDO> localDevices = boundDevices(config.getId());
        Set<String> expected = new HashSet<>();
        for (IotDeviceDO device : localDevices) {
            String sn = snOf(device);
            if (sn == null) continue;
            for (String eventType : EVENT_TYPES) expected.add(sn + "|" + eventType);
        }
        // ① 缺失 → 补 add（按设备去重批量）
        Set<String> missingDevices = new LinkedHashSet<>();
        for (String key : expected) {
            if (!remote.containsKey(key)) missingDevices.add(key.substring(0, key.indexOf('|')));
        }
        if (!missingDevices.isEmpty()) {
            try {
                for (List<String> batch : partition(new ArrayList<>(missingDevices), 500)) { // v1.1 单次≤500
                    client.subscriptionScopeAdd(config, config.getSubscriptionId(), batch);
                }
                log.info("[及时优对账补齐scope] connection={} devices={}", config.getId(), missingDevices.size());
            } catch (JsyApiException failure) {
                log.warn("[及时优对账补齐失败] connection={} code={} msg={}",
                        config.getId(), failure.code, failure.getMessage());
            }
        }
        // ② 多余 → 告警不自动删（设计稿 §6.4，防误删需人工确认）
        for (String key : remote.keySet()) {
            if (!expected.contains(key)) {
                log.warn("[及时优对账发现多余scope] connection={} scope={}（本地无对应设备，不自动删除，请人工确认）",
                        config.getId(), key);
            }
        }
        // ③ 同步 scopeId 到本地表
        upsertLocalScopes(config, localDevices, remote);
    }

    /** 用 subscription/list 的 scopeId 回填本地映射表（scope/remove 需要）。 */
    private void refreshScopeIds(IotThirdPartyConnectionDO config, long subscriptionId) {
        try {
            List<SubscriptionInfo> list = client.subscriptionList(config, 1, 100);
            Map<String, Long> remote = new HashMap<>();
            for (SubscriptionInfo s : list) {
                if (s.id() != subscriptionId) continue;
                for (var scope : s.scopes()) remote.put(scope.scopeValue() + "|" + scope.eventType(), scope.id());
            }
            List<IotDeviceDO> localDevices = boundDevices(config.getId());
            upsertLocalScopes(config, localDevices, remote);
        } catch (JsyApiException failure) {
            log.warn("[及时优scopeId回填失败] connection={} code={} msg={}（对账将重试）",
                    config.getId(), failure.code, failure.getMessage());
        }
    }

    private void upsertLocalScopes(IotThirdPartyConnectionDO config, List<IotDeviceDO> localDevices,
                                   Map<String, Long> remote) {
        for (IotDeviceDO device : localDevices) {
            String sn = snOf(device);
            if (sn == null) continue;
            for (String eventType : EVENT_TYPES) {
                Long scopeId = remote.get(sn + "|" + eventType);
                IotJsyScopeDO row = scopes.selectByDeviceAndEvent(device.getId(), eventType);
                if (row == null && scopeId != null) {
                    row = new IotJsyScopeDO();
                    row.setDeviceId(device.getId());
                    row.setConnectionId(config.getId());
                    row.setEventType(eventType);
                    row.setScopeId(scopeId);
                    scopes.insert(row);
                } else if (row != null && scopeId != null && !scopeId.equals(row.getScopeId())) {
                    row.setScopeId(scopeId);
                    scopes.updateById(row);
                }
            }
        }
    }

    // ==================== 工具 ====================

    private String callbackUrl(IotThirdPartyConnectionDO config) {
        String base = properties.getCallback().getPublicBaseUrl();
        if (base == null || base.isBlank()) return null;
        return base.replaceAll("/+$", "") + "/iot/jsy/callback/" + config.getId();
    }

    private List<String> registeredDeviceSns(Long connectionId) {
        return boundDevices(connectionId).stream()
                .map(JsySubscriptionSyncService::snOf).filter(Objects::nonNull).toList();
    }

    /**
     * 连接下的三方设备（与 IotRegisteredDeviceRealtime.reload 同解析方式：按产品绑定关系）。
     * [IOT-DEPLOY] 2026-11-24 联调缺陷修正：不能按 device.thirdPartyConnectionId 查——该字段要等
     * 首次数据回填，订阅创建时通常为 null，导致 scope 列表为空、create 被对方拒绝（scopes 必填）。
     */
    private List<IotDeviceDO> boundDevices(Long connectionId) {
        List<Long> productIds = products.selectList(new LambdaQueryWrapper<IotProductDO>()
                        .eq(IotProductDO::getThirdPartyConnectionId, connectionId))
                .stream().map(IotProductDO::getId).toList();
        if (productIds.isEmpty()) return List.of();
        return devices.selectList(new LambdaQueryWrapper<IotDeviceDO>()
                .in(IotDeviceDO::getProductId, productIds)
                .eq(IotDeviceDO::getDeviceType, 3));
    }

    /** 设备 SN：externalDeviceId 优先，未回填时用 deviceName（三方登记约定 deviceName=SN）。 */
    private static String snOf(IotDeviceDO device) {
        if (device.getExternalDeviceId() != null && !device.getExternalDeviceId().isBlank()) {
            return device.getExternalDeviceId();
        }
        return device.getDeviceName() == null || device.getDeviceName().isBlank() ? null : device.getDeviceName();
    }

    private void runInTenant(Long connectionId, java.util.function.Consumer<IotThirdPartyConnectionDO> task) {
        IotThirdPartyConnectionDO config = connections.selectById(connectionId);
        if (config == null || !"jsy".equals(config.getAdapterType())) return;
        TenantUtils.execute(config.getTenantId(), () -> task.accept(config));
    }

    private static List<List<String>> partition(List<String> list, int size) {
        List<List<String>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return parts;
    }

    /** 事务内提交则等 afterCommit 再执行（与 IotRegisteredDeviceRealtime.changed 同模式）；无事务直接执行。 */
    private static void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { task.run(); }
            });
        } else {
            task.run();
        }
    }
}
