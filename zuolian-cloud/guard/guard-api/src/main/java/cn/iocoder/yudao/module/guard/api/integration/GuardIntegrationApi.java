package cn.iocoder.yudao.module.guard.api.integration;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.enums.GuardApiConstants;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;

/** 消费方仅依赖此 API；远程模式显式登记此 Feign client。 */
@FeignClient(name = GuardApiConstants.NAME, contextId = "guardIntegrationApi")
public interface GuardIntegrationApi {
    @PostMapping(GuardApiConstants.PREFIX + "/integration/connectivity/check")
    CommonResult<GuardConnectivityRespDTO> checkConnectivity(
            @RequestHeader(value = "Authorization", required = false) String authorization);
}
