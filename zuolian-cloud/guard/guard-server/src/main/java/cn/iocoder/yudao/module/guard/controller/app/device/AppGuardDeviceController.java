package cn.iocoder.yudao.module.guard.controller.app.device;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;

import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceSnapshot;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] Stable App paths in integrated/standalone Guard; membership checked
 * from real framework identity, never memberId/serialNo supplied by the client.
 */
@RestController
@Validated
@RequestMapping("/guard/device")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class AppGuardDeviceController {
    @Resource private GuardDeviceService service;
    @Resource private cn.iocoder.yudao.module.guard.service.device.GuardRealtimeSocket realtime;
    private long tenant() {
        var user=cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        if(user==null || user.getTenantId()==null) throw new cn.iocoder.yudao.framework.common.exception.ServiceException(401,"请先登录");
        return user.getTenantId();
    }
    private long member() {
        var user=SecurityFrameworkUtils.getLoginUser();
        if(user==null) throw new ServiceException(401,"请先登录");
        if(!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403,"请使用会员账号");
        return user.getId();
    }
    public record Start(@NotNull @Positive Long deviceId,
                        @Pattern(regexp="[a-f0-9]{32}") String replaceSessionId) { }
    public record SessionAction(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String sessionId,@NotNull @Positive Integer version) { }
    /** [IOT-DEPLOY] 2026-11-06 bind step-1 takes the label serial (letters allowed, e.g. Z4U524060063);
     * every other endpoint keeps the platform id (Long) echoed by bind. */
    public record Bind(@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,64}") String deviceId) { }
    /** [IOT-DEPLOY] 2026-11-05 two-step bind step-1 (07 design): associate device with login member. */
    @PostMapping("/bind")
    public CommonResult<Map<String,Object>> bind(@Valid @RequestBody Bind body) {
        return success(service.bindDevice(tenant(),member(),body.deviceId()));
    }
    /** [IOT-DEPLOY] 2026-11-07 home multi-device subscribe: deviceIds (up to 20) takes precedence;
     * single deviceId stays for the device detail page (07 design, unchanged). */
    public record Ticket(@Positive Long deviceId,@Size(max=20) List<Long> deviceIds) { }
    @PostMapping("/realtime-ticket")
    public CommonResult<Map<String,String>> realtimeTicket(@Valid @RequestBody Ticket body) {
        List<Long> devices;
        if(body.deviceIds()!=null && !body.deviceIds().isEmpty()) devices=body.deviceIds();
        else {
            if(body.deviceId()==null) throw new ServiceException(400,"deviceId 或 deviceIds 必填");
            devices=List.of(body.deviceId());
        }
        return success(Map.of("ticket",realtime.ticket(tenant(),member(),devices),"path","/guard-ws/connect"));
    }
    @GetMapping("/page")
    public CommonResult<Map<String,Object>> page(@RequestParam(defaultValue="1") int pageNo,@RequestParam(defaultValue="20") int pageSize) {
        return success(service.devices(tenant(),member(),pageNo,pageSize));
    }
    @GetMapping("/get")
    public CommonResult<Map<String,Object>> get(@RequestParam @Positive Long deviceId) { return success(service.detail(tenant(),member(),deviceId)); }
    @GetMapping("/realtime/get")
    public CommonResult<Map<String,Object>> realtime(@RequestParam @Positive Long deviceId) { return get(deviceId); }
    /** [IOT-DEPLOY] 2026-12-02 主控详情子设备管理（用户规则：主控里可解绑/绑定子设备）：
     * 列表只读（member 须对主控有授权）；解绑仅守护对象 owner，ACTIVE 快检阻断。
     * 身份取自安全框架，IoT 元数据仅经 API；集成/独立同路径。绑定新子设备复用既有
     * /guard/device/bind + /guard/subject/bind-device 两步链（subjectId 预选）。 */
    @GetMapping("/hub-sub-devices")
    public CommonResult<Map<String,Object>> hubSubDevices(@RequestParam @Positive Long deviceId) {
        return success(service.hubSubDevices(tenant(),member(),deviceId));
    }
    public record HubUnbind(@NotNull @Positive Long deviceId) { }
    @PostMapping("/hub-unbind")
    public CommonResult<Boolean> hubUnbind(@Valid @RequestBody HubUnbind body) {
        return success(service.hubUnbind(tenant(),member(),body.deviceId()));
    }
    @PostMapping("/quick-check/start")
    public CommonResult<Map<String,Object>> start(@Valid @RequestBody Start body,@RequestHeader("X-Request-Id") String requestId) {
        return success(service.start(tenant(),member(),body.deviceId(),requestId,body.replaceSessionId()));
    }
    @GetMapping("/quick-check/status")
    public CommonResult<Map<String,Object>> status(@RequestParam String sessionId) { return success(service.status(tenant(),member(),sessionId)); }
    @GetMapping("/quick-check/report/get")
    public CommonResult<Map<String,Object>> report(@RequestParam String sessionId) { return success(service.report(tenant(),member(),sessionId)); }
    @PostMapping("/quick-check/stop")
    public CommonResult<Map<String,Object>> stop(@Valid @RequestBody SessionAction body) { return success(service.stop(tenant(),member(),body.sessionId(),body.version())); }
    @PostMapping("/quick-check/report/retry")
    public CommonResult<Map<String,Object>> retry(@Valid @RequestBody SessionAction body) { return success(service.retry(tenant(),member(),body.sessionId(),body.version())); }
    @GetMapping("/quick-check/page")
    public CommonResult<List<Map<String,Object>>> history(@RequestParam @Positive Long deviceId,@RequestParam(defaultValue="1") int pageNo,@RequestParam(defaultValue="20") int pageSize,
            @RequestParam(defaultValue="false") boolean reportOnly) {
        return success(service.history(tenant(),member(),deviceId,pageNo,pageSize,reportOnly));
    }
}
