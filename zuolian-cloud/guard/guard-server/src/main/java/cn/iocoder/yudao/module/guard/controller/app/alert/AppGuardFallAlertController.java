package cn.iocoder.yudao.module.guard.controller.app.alert;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.guard.service.alert.GuardFallAlertService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] App fall alert reads (member-scoped). Stable App path in integrated/standalone Guard;
 * identity from the security framework, never client-supplied. Alerts are persisted by the IoT alarm
 * consumer; the mini-program realtime in-app alert runs on the existing realtime channel (phase-1).
 */
@RestController
@Validated
@RequestMapping("/guard/fall-alert")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class AppGuardFallAlertController {
    @Resource private GuardFallAlertService service;
    private long tenant() {
        var user=SecurityFrameworkUtils.getLoginUser();
        if(user==null || user.getTenantId()==null) throw new ServiceException(401,"请先登录");
        return user.getTenantId();
    }
    private long member() {
        var user=SecurityFrameworkUtils.getLoginUser();
        if(user==null) throw new ServiceException(401,"请先登录");
        if(!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403,"请使用会员账号");
        return user.getId();
    }
    @GetMapping("/page")
    public CommonResult<Map<String,Object>> page(@RequestParam(defaultValue="1") int pageNo,@RequestParam(defaultValue="20") int pageSize) {
        return success(service.alerts(tenant(),member(),pageNo,pageSize));
    }
    @GetMapping("/get")
    public CommonResult<Map<String,Object>> get(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String id) {
        return success(service.alert(tenant(),member(),id));
    }
    public record MarkRead(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String id) { }
    @PostMapping("/mark-read")
    public CommonResult<Boolean> markRead(@Valid @RequestBody MarkRead body) {
        return success(service.markRead(tenant(),member(),body.id()));
    }
}
