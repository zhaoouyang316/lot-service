package cn.iocoder.yudao.module.iot.controller.admin.thirdparty;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyMonitoringService;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] Shared POST recovery contract in both modes; device-update permission required.
 * GET status is read-only; service owns Redis command lock, eligibility and report reuse.
 */
@RestController
@RequestMapping("/iot/third-party-monitoring")
public class IotThirdPartyMonitoringController {
    @Resource private IotThirdPartyMonitoringService service;
    @GetMapping("/status")
    @PreAuthorize("@ss.hasPermission('iot:device:query')")
    public CommonResult<Map<String, String>> status(@RequestParam Long deviceId) { return success(service.status(deviceId)); }
    @PostMapping("/start")
    @PreAuthorize("@ss.hasPermission('iot:device:update')")
    public CommonResult<Map<String, String>> start(@RequestParam Long deviceId) { return success(service.execute(deviceId, "start")); }
    @PostMapping("/ensure-monitoring")
    @PreAuthorize("@ss.hasPermission('iot:device:update')")
    public CommonResult<Map<String, String>> ensureMonitoring(@RequestParam Long deviceId) {
        return success(service.ensureMonitoring(deviceId));
    }
    @PostMapping("/stop")
    @PreAuthorize("@ss.hasPermission('iot:device:update')")
    public CommonResult<Map<String, String>> stop(@RequestParam Long deviceId) { return success(service.execute(deviceId, "stop")); }
}
