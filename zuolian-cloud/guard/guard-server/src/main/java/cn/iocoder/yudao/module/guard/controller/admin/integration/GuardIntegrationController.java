package cn.iocoder.yudao.module.guard.controller.admin.integration;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.service.integration.GuardIntegrationService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@RestController
@ConditionalOnProperty(prefix = "guard.diagnostics", name = "http-enabled", havingValue = "true")
@RequestMapping("/guard/integration")
public class GuardIntegrationController {
    private final GuardIntegrationService service;
    public GuardIntegrationController(GuardIntegrationService service) { this.service = service; }

    /** 最终地址：POST /admin-api/guard/integration/connectivity/check。 */
    @PostMapping("/connectivity/check")
    public CommonResult<GuardConnectivityRespDTO> checkConnectivity() {
        return CommonResult.success(service.checkConnectivity());
    }
}
