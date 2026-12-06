package cn.iocoder.yudao.module.guard.controller.admin.hub;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] 2026-11-14 14 设计 §5：后台「中控模拟运维页」— 管理员凭设备名换取中控设备
 * 影子会员的 IM token，走与 AppGuardHubController#imToken 完全相同的 service 路径
 * （hub 解析 + hubImToken 签发），差异仅在身份来源：设备端用 X-Hub-Id 头自证，管理端由
 * 管理员显式传入 deviceName（deviceName 解析即身份校验：401 未建档 / 403 非主控产品）。
 * 聚合/独立部署同路径；权限串 guard:hub-im:operate（菜单 SQL 配置，超管默认放行）。 */
@RestController
@Validated
@RequestMapping("/guard/hub-im")
@PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:hub-im:operate')")
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
public class AdminGuardHubController {

    @Resource
    private GuardDeviceService service;

    public record ImTokenQuery(@NotBlank(message = "设备名不能为空") String deviceName) { }

    /** 换取设备影子会员 MEMBER accessToken（连 /infra/ws 收家属留言 / 调 app-api 发家书）。 */
    @PostMapping("/im/token")
    public CommonResult<Map<String, Object>> imToken(@Valid @RequestBody ImTokenQuery body) {
        if (body.deviceName().isBlank()) {
            throw new ServiceException(400, "设备名不能为空");
        }
        GuardDeviceService.HubContext ctx = service.hub(body.deviceName());
        Map<String, Object> view = new LinkedHashMap<>(service.hubImToken(ctx));
        view.put("deviceName", ctx.deviceName());
        return success(view);
    }

    /** 中控设备总览（14 设计 §5 管理页）：hub 身份 + 守护对象 + 绑定家属 + 影子会员只读聚合，
     * 不签发 token；IM 未启用/影子未建档不报错，仅置空对应字段。 */
    @GetMapping("/overview")
    public CommonResult<Map<String, Object>> overview(
            @RequestParam("deviceName") @NotBlank(message = "设备名不能为空") String deviceName) {
        if (deviceName.isBlank()) {
            throw new ServiceException(400, "设备名不能为空");
        }
        GuardDeviceService.HubContext ctx = service.hub(deviceName.trim());
        return success(service.hubImOverview(ctx));
    }
}
