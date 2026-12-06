package cn.iocoder.yudao.module.guard.controller.admin.alert;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.guard.service.alert.GuardFallAlertService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] Admin tenant-level fall alert reads behind guard:fall-alert:query (same permission
 * seeding rule as guard:device:assign). Stable admin path in integrated/standalone Guard; the service
 * layer re-checks the permission so local API and remote HTTP share one boundary.
 */
@RestController
@RequestMapping("/guard/fall-alert")
@PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:fall-alert:query')")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardFallAlertController {
    @Resource private GuardFallAlertService service;
    private long tenant() {
        var user=SecurityFrameworkUtils.getLoginUser();
        if(user==null || user.getTenantId()==null) throw new ServiceException(401,"请先登录");
        return user.getTenantId();
    }
    @GetMapping("/page")
    public CommonResult<Map<String,Object>> page(@RequestParam(defaultValue="1") int pageNo,@RequestParam(defaultValue="20") int pageSize,
            @RequestParam(required=false) @Positive Long deviceId,@RequestParam(required=false) @Positive Long memberId,
            @RequestParam(required=false) @Pattern(regexp="FALL|HEARTBEAT|HELP") String alertType,
            @RequestParam(required=false) @Pattern(regexp="UNHANDLED|CONFIRMED|FALSE_ALARM") String handleStatus) {
        return success(service.adminAlerts(tenant(),pageNo,pageSize,deviceId,memberId,alertType,handleStatus));
    }
    @GetMapping("/get")
    public CommonResult<Map<String,Object>> get(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String id) {
        return success(service.adminAlert(tenant(),id));
    }
    public record HandleReq(@NotBlank @Pattern(regexp="CONFIRMED|FALSE_ALARM") String handleStatus,
            @Size(max=256) String remark) { }
    /** 2026-11-24 告警人工处理（04 §7.3）：已确认/误报；处理人取登录 admin（身份不信任客户端）；service 层权限复核。 */
    @PostMapping("/handle")
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:fall-alert:handle')")
    public CommonResult<Map<String,Object>> handle(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String id,
            @Valid @RequestBody HandleReq req) {
        var user=SecurityFrameworkUtils.getLoginUser();
        if(user==null) throw new ServiceException(401,"请先登录");
        return success(service.handleAlert(tenant(),id,req.handleStatus(),String.valueOf(user.getId()),req.remark()));
    }
}
