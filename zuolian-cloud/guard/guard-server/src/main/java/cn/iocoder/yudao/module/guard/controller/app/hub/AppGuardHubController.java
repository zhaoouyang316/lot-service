package cn.iocoder.yudao.module.guard.controller.app.hub;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] 2026-11-10 control-hub screen APIs (11 design §2, D14): no member login and no
 * tenant header — X-Hub-Id (the XXSH deviceName) resolves hub id + tenant from the IoT device row
 * on every request (GuardDeviceService.hub). Security permits the path; the per-request identity
 * check is that resolution (401 unknown hub, 403 wrong product). Responses follow the app
 * conventions: CommonResult, string ids, epoch millis, null for missing values.
 * Stable path in integrated/standalone Guard; IoT stays behind its API contract only. */
@RestController
@Validated
@RequestMapping("/guard/hub")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class AppGuardHubController {
    @Resource private GuardDeviceService service;
    private GuardDeviceService.HubContext ctx(String header) {
        if(header==null || header.isBlank()) throw new ServiceException(401,"缺少X-Hub-Id请求头");
        return service.hub(header);
    }
    /** H1: subjects + devices + latest metrics + mqttTopic list for MQTT subscription. */
    @GetMapping("/devices")
    public CommonResult<Map<String,Object>> devices(@RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubDevices(ctx(hub)));
    }
    /** H2: subject switch list under the hub. */
    @GetMapping("/subjects")
    public CommonResult<Map<String,Object>> subjects(@RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubSubjectsView(ctx(hub)));
    }
    /** H3: device-scoped quick-check history (any initiator) with reportUrl per row. */
    @GetMapping("/history")
    public CommonResult<Map<String,Object>> history(@RequestHeader("X-Hub-Id") String hub,
            @RequestParam @Positive Long deviceId,@RequestParam(defaultValue="1") int pageNo,@RequestParam(defaultValue="20") int pageSize) {
        return success(service.hubHistoryView(ctx(hub),deviceId,pageNo,pageSize));
    }
    public record Start(@NotNull @Positive Long deviceId) { }
    /** H4: quick-check start from the screen; hub-originated sessions store member_id=0. */
    @PostMapping("/quick-check/start")
    public CommonResult<Map<String,Object>> start(@Valid @RequestBody Start body,
            @RequestHeader("X-Hub-Id") String hub,@RequestHeader("X-Request-Id") String requestId) {
        return success(service.hubStart(ctx(hub),body.deviceId(),requestId));
    }
    @GetMapping("/quick-check/status")
    public CommonResult<Map<String,Object>> status(@RequestHeader("X-Hub-Id") String hub,@RequestParam String sessionId) {
        return success(service.hubStatus(ctx(hub),sessionId));
    }
    /** [IOT-DEPLOY] 2026-11-14 14 设计 §2.2: control-hub exchanges its X-Hub-Id for an IM WS token
     * (shadow member, MEMBER userType). The device connects /infra/ws with it to receive family
     * text/voice messages; re-call to refresh after expiresTime. */
    @PostMapping("/im/token")
    public CommonResult<Map<String,Object>> imToken(@RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubImToken(ctx(hub)));
    }
    public record SessionAction(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String sessionId,@NotNull @Positive Integer version) { }
    @PostMapping("/quick-check/stop")
    public CommonResult<Map<String,Object>> stop(@Valid @RequestBody SessionAction body,@RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubStop(ctx(hub),body.sessionId(),body.version()));
    }
}
