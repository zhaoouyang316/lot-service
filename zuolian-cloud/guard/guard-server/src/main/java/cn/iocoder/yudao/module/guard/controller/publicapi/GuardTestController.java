package cn.iocoder.yudao.module.guard.controller.publicapi;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.enums.GuardApiConstants;
import jakarta.annotation.security.PermitAll;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 本地响应测试，不读取凭证、不建立外部连接。 */
@RestController
@RequestMapping("/v2-pass/guard/test")
public class GuardTestController {
    @PermitAll
    @GetMapping("/ping")
    public CommonResult<PingResult> ping() {
        return CommonResult.success(new PingResult(GuardApiConstants.NAME, "UP"));
    }

    public record PingResult(String service, String status) { }
}
