package cn.iocoder.yudao.module.guard.controller.app.subject;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** [IOT-DEPLOY] 2026-11-05 two-step bind flow step-2 (07 design). Stable App paths in
 * integrated/standalone Guard; identity from the security framework, never client-supplied.
 * Admin /guard/device-assignment/* endpoints stay unchanged (C01 coexistence, same tables).
 */
@RestController
@Validated
@RequestMapping("/guard/subject")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class AppGuardSubjectController {
    @Resource private GuardDeviceService service;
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
    public record Create(@NotBlank @Size(max=64) String name) { }
    public record BindDevice(@NotNull @Positive Long deviceId,@NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId) { }
    /** [IOT-DEPLOY] 2026-11-17 App self-service hub binding (user rule: hub 可后补不强制，App 与
     * admin update-hub 同一条写入链)：input is the printed serial (letters allowed) or the numeric
     * platform id — server resolves SN-first（与 /guard/device/bind 同链）；owner-only；1v1 与级联
     * 由 repository.updateSubjectHub 保持。 */
    public record BindHub(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId,
        @NotBlank @Size(max=64) @Pattern(regexp="[A-Za-z0-9_.:-]+") String hubDeviceId) { }
    @PostMapping("/create")
    public CommonResult<Map<String,Object>> create(@Valid @RequestBody Create body) {
        return success(service.createMySubject(tenant(),member(),body.name()));
    }
    @GetMapping("/my-list")
    public CommonResult<Map<String,Object>> myList() {
        return success(Map.of("list",service.mySubjectList(tenant(),member())));
    }
    @PostMapping("/bind-device")
    public CommonResult<Map<String,Object>> bindDevice(@Valid @RequestBody BindDevice body) {
        return success(service.bindSubjectDevice(tenant(),member(),body.deviceId(),body.subjectId()));
    }
    @PostMapping("/bind-hub")
    public CommonResult<Map<String,Object>> bindHub(@Valid @RequestBody BindHub body) {
        return success(service.bindMySubjectHub(tenant(),member(),body.subjectId(),body.hubDeviceId()));
    }
}
