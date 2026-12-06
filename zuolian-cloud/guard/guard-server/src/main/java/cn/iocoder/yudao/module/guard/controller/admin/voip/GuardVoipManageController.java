package cn.iocoder.yudao.module.guard.controller.admin.voip;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import cn.iocoder.yudao.module.guard.service.voip.GuardVoipService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.Map;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 后台 VOIP 管理（设备注册 / 授权关系 / 通话记录）。
 *
 * <p>[IOT-DEPLOY] Admin tenant-level reads behind guard:voip-*:query（权限单独 seeding，同
 * guard:fall-alert:query 规则）。re-register 走 X-Hub-Id 同一解析链（deviceService.hub）重试
 * wecooper addDevice；stable admin path in integrated/standalone Guard。
 */
@RestController
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
public class GuardVoipManageController {
    @Resource private GuardVoipService service;
    @Resource private GuardDeviceService deviceService;
    private long tenant() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null || user.getTenantId() == null) throw new ServiceException(401, "请先登录");
        return user.getTenantId();
    }
    private static void page(int pageNo, int pageSize) {
        if (pageNo < 1 || pageNo > 10000 || pageSize < 1 || pageSize > 100) throw new ServiceException(400, "分页参数无效");
    }

    // ==================== 设备注册 ====================

    @GetMapping("/guard/voip/device/page")
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:voip-device:query')")
    public CommonResult<Map<String, Object>> devicePage(@RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize, @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String nameLike) {
        page(pageNo, pageSize);
        return success(service.adminDevicePage(tenant(), pageNo, pageSize, status, nameLike));
    }
    public record ReRegister(@NotBlank @Size(max = 64) String deviceName) { }
    /** 重试 wecooper addDevice（入参为 XXSH 设备编号 = X-Hub-Id 同一命名空间）。 */
    @PostMapping("/guard/voip/device/re-register")
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:voip-device:re-register')")
    public CommonResult<Boolean> reRegister(@Valid @RequestBody ReRegister body) {
        service.register(deviceService.hub(body.deviceName()));
        return success(true);
    }

    // ==================== 授权关系 ====================

    @GetMapping("/guard/voip/auth/page")
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:voip-auth:query')")
    public CommonResult<Map<String, Object>> authPage(@RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize, @RequestParam(required = false) Integer status,
            @RequestParam(required = false) @Positive Long hubDeviceId) {
        page(pageNo, pageSize);
        return success(service.adminAuthPage(tenant(), pageNo, pageSize, status, hubDeviceId));
    }

    // ==================== 通话记录 ====================

    @GetMapping("/guard/voip/call/page")
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:voip-call:query')")
    public CommonResult<Map<String, Object>> callPage(@RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize, @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer direction, @RequestParam(required = false) @Positive Long hubDeviceId) {
        page(pageNo, pageSize);
        return success(service.adminCallPage(tenant(), pageNo, pageSize, status, direction, hubDeviceId));
    }
}
