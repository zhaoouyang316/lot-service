package cn.iocoder.yudao.module.im.controller.admin.rtc;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.im.service.rtc.ImH5CallTestService;
import org.springframework.web.bind.annotation.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@RequestMapping("/im/rtc/h5-test")
public class ImH5CallTestController {
    private final ImH5CallTestService service;
    public ImH5CallTestController(ImH5CallTestService service) { this.service = service; }
    public record Join(String roomCode) {}

    @ApiAccessLog(enable = false)
    @PostMapping("/join")
    public CommonResult<ImH5CallTestService.Launch> join(@RequestBody Join request) {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(401, "请先登录");
        if (!UserTypeEnum.ADMIN.getValue().equals(user.getUserType())) throw new ServiceException(403, "请使用后台账号");
        return success(service.join(TenantContextHolder.getRequiredTenantId(), user.getId(), request.roomCode()));
    }
}
