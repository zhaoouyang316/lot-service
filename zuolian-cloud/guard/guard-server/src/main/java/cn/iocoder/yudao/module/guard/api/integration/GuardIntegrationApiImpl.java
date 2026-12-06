package cn.iocoder.yudao.module.guard.api.integration;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.service.integration.GuardIntegrationService;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@RestController
@ConditionalOnProperty(prefix = "guard.diagnostics", name = "http-enabled", havingValue = "true")
public class GuardIntegrationApiImpl implements GuardIntegrationApi {
    private final GuardIntegrationService service;
    public GuardIntegrationApiImpl(GuardIntegrationService service) { this.service = service; }
    @Override
    public CommonResult<GuardConnectivityRespDTO> checkConnectivity(String authorization) {
        return CommonResult.success(service.checkConnectivity());
    }
}
