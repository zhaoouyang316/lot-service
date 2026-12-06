package cn.iocoder.yudao.module.iot.api.guard;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.iot.enums.ApiConstants;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** [IOT-DEPLOY] IoT-owned serializable contract. Local implementation in integrated mode;
 * Feign transport in Guard standalone mode. Service key is internal, never sent to App.
 */
public interface IotGuardDeviceApi {
    String PREFIX = ApiConstants.PREFIX + "/guard-device";
    @PostMapping(PREFIX + "/snapshots")
    CommonResult<List<IotGuardDeviceSnapshot>> snapshots(@RequestHeader("X-Guard-Service-Key") String key,
                                                        @RequestBody List<Long> ids, @RequestHeader("tenant-id") Long tenant);
    /** [IOT-DEPLOY] 2026-11-06 Guard App bind step-1: resolve label serials (external_device_id,
     * with device_name fallback when external is blank) to snapshots. Platform ids stay internal
     * to this contract and are echoed only inside the snapshot. */
    @PostMapping(PREFIX + "/snapshots-by-serial")
    CommonResult<List<IotGuardDeviceSnapshot>> snapshotsBySerial(@RequestHeader("X-Guard-Service-Key") String key,
                                                                 @RequestBody List<String> serials, @RequestHeader("tenant-id") Long tenant);
    /** [IOT-DEPLOY] 2026-11-10 control-hub self-identity (11 design §2/D14): resolve hub id + tenant
     * by the hub's deviceName (XXSH...) with NO tenant header — the tenant IS the result, recovered
     * from the IoT device row across tenants (executeIgnore inside). Guard-hub product only;
     * 401 = hub not onboarded, 403 = device exists but is not a guard-hub. The service key stays
     * the only credential; same contract works integrated (local bean) and Guard-standalone (Feign). */
    @PostMapping(PREFIX + "/hub-identity")
    CommonResult<HubIdentity> hubIdentity(@RequestHeader("X-Guard-Service-Key") String key,
                                          @RequestBody HubQuery query);
    /** [IOT-DEPLOY] 2026-11-14 bind-flow hub detection (user rule: hub↔subject 1:1): tenant-scoped check
     * whether the given device id IS a guard-hub product. Success data carries the identity when it is,
     * null when it is not (never 404/403 — the bind flow treats null as "normal device"). Additive
     * contract; same key gate; works integrated (local bean) and Guard-standalone (Feign).
     * 2026-11-15 IM hub-shadow closure (user rule: 家属↔中控绑定由 guard_device_subject.owner+hub 承载):
     * HubIdentity adds deviceName (the XXSH namespace value hubByName matches on) so bind hooks can
     * build the SAME shadow member as X-Hub-Id/hubImToken without a second lookup — snapshots().name
     * must NOT be used (nickname would fork the shadow into two members). */
    @PostMapping(PREFIX + "/hub-identity-by-id")
    CommonResult<HubIdentity> hubIdentityById(@RequestHeader("X-Guard-Service-Key") String key,
                                              @RequestBody Long deviceId, @RequestHeader("tenant-id") Long tenant);
    /** [IOT-DEPLOY] 2026-11-15 admin bind-flow device fuzzy search (user rule: 输入后下拉回显候选)：
     * tenant-scoped read-only LIKE over external_device_id/device_name/nickname, capped (default 10,
     * max 20), %/_ wildcards stripped from the keyword; Guard never reads iot_device directly (IOT-03).
     * Brief rows carry only the fields the admin dropdown needs; same key gate; works integrated
     * (local bean) and Guard-standalone (Feign). Empty keyword -> empty list, never 4xx. */
    @PostMapping(PREFIX + "/search-devices")
    CommonResult<List<DeviceBrief>> searchDevices(@RequestHeader("X-Guard-Service-Key") String key,
                                                  @RequestBody KeywordQuery query, @RequestHeader("tenant-id") Long tenant);
    /** [IOT-DEPLOY] Idempotently configure a Zhongwuyun device subscription after App binding.
     * Tenant+service-key scoped, local/Feign identical. PENDING means persisted, not broker ACK;
     * WAITING_ENABLED preserves product publication/connection enablement; other vendors SKIPPED.
     * updated reports whether a device number was appended. Never starts monitoring. */
    @PostMapping(PREFIX + "/ensure-subscription")
    CommonResult<Subscription> ensureSubscription(@RequestHeader("X-Guard-Service-Key") String key,
                                                  @RequestBody Long deviceId, @RequestHeader("tenant-id") Long tenant);
    record Subscription(Long deviceId, Long connectionId, boolean updated, String state) { }
    record HubQuery(String deviceName) { }
    record HubIdentity(Long deviceId, Long tenantId, String deviceName) { }
    record KeywordQuery(String keyword, Integer limit) { }
    record DeviceBrief(String deviceId, String name, String serialNo, Integer deviceType, String templateKey) { }
    @PostMapping(PREFIX + "/command")
    CommonResult<Map<String,String>> command(@RequestHeader("X-Guard-Service-Key") String key,
                                             @RequestBody Command command, @RequestHeader("tenant-id") Long tenant);
    record Command(Long deviceId, String serialNo, String reportId, String action) { }
}
