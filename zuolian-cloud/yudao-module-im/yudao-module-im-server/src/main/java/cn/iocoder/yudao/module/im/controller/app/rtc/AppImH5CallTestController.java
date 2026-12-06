package cn.iocoder.yudao.module.im.controller.app.rtc;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.aop.TenantIgnore;
import cn.iocoder.yudao.module.im.service.rtc.ImH5CallTestService;
import jakarta.annotation.security.PermitAll;
import org.springframework.web.bind.annotation.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@RequestMapping("/im/rtc/h5-test")
public class AppImH5CallTestController {
    private final ImH5CallTestService service;
    public AppImH5CallTestController(ImH5CallTestService service) { this.service = service; }

    @ApiAccessLog(enable = false)
    @PostMapping("/create")
    public CommonResult<ImH5CallTestService.Launch> create() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(401, "请先登录");
        if (!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403, "请使用会员账号");
        return success(service.create(TenantContextHolder.getRequiredTenantId(), user.getId()));
    }

    public record Ticket(String ticket) {}

    /** 仅此端点免登录；一次性票据确定身份、租户及房间，不能指定其他房间/用户。 */
    @ApiAccessLog(enable = false)
    @PostMapping("/redeem")
    @PermitAll
    @TenantIgnore
    public CommonResult<ImH5CallTestService.Connection> redeem(@RequestBody Ticket request) {
        return success(service.redeem(request.ticket()));
    }
}
