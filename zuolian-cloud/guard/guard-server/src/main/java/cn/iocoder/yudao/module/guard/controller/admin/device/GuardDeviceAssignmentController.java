package cn.iocoder.yudao.module.guard.controller.admin.device;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;

import cn.iocoder.yudao.module.guard.service.device.GuardDeviceRepository;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/** Administrative assignment only, not App claiming. Gateway children require explicit binding. */
@RestController
@RequestMapping("/guard/device-assignment")
@PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:device:assign')")
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardDeviceAssignmentController {
    @Resource private GuardDeviceService service;
    private long tenant() {
        var user=cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUser();
        if(user==null || user.getTenantId()==null) throw new cn.iocoder.yudao.framework.common.exception.ServiceException(401,"请先登录");
        return user.getTenantId();
    }
    public record Subject(@NotBlank @Size(max=64) String name) { }
    /** 2026-11-15 手输设备改为编号字符串（标签 SN，可含字母；纯数字时后端兼容按平台 id 解析） */
    public record Assignment(@NotBlank @Size(max=64) @Pattern(regexp="[A-Za-z0-9_.:-]+") String deviceId,
        @NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId) { }
    public record Grant(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId,@NotNull @Positive Long memberId,@NotNull Boolean enabled,
        @Pattern(regexp="OWNER|MEMBER|VIEWER",message="角色仅支持 OWNER/MEMBER/VIEWER") String role) { }
    @PostMapping("/subject/create")
    public CommonResult<String> create(@Valid @RequestBody Subject body) { return success(service.createSubject(tenant(),body.name())); }
    @GetMapping("/subject/list")
    public CommonResult<List<Map<String,Object>>> list() { return success(service.subjects(tenant())); }
    /** [IOT-DEPLOY] 2026-11-06 member detail view: guard families/roles and their bound devices. */
    @GetMapping("/member-guard")
    public CommonResult<Map<String,Object>> memberGuard(@RequestParam @Positive Long memberId) {
        return success(service.memberGuard(tenant(),memberId));
    }
    public record MemberSubject(@NotNull @Positive Long memberId,@Size(max=64) String name,@Positive Long hubDeviceId) { }
    /** [IOT-DEPLOY] 2026-11-07 member-guard create: subject owned by the member with optional control-hub id;
     * the OWNER grant is applied server-side so App access() finds a grant row. */
    @PostMapping("/subject/create-member")
    public CommonResult<String> createMember(@Valid @RequestBody MemberSubject body) {
        return success(service.createMemberSubject(tenant(),body.memberId(),body.hubDeviceId(),body.name()));
    }
    /** [IOT-DEPLOY] 2026-11-07 member-guard rename: admin renames a subject, uniqueness scoped to the owner. */
    public record RenameSubject(@NotBlank @Size(max=64) String name) { }
    @PostMapping("/subject/rename")
    public CommonResult<Boolean> rename(@RequestParam @Pattern(regexp="[a-f0-9]{32}") String subjectId,
        @Valid @RequestBody RenameSubject body) {
        service.renameSubject(tenant(),subjectId,body.name());return success(true);
    }
    /** [IOT-DEPLOY] 2026-11-07 member-guard update-hub: admin changes the control-hub (null clears it);
     * already bound rows cascade to the new hub in the repository. */
    public record UpdateHub(@NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId,@Positive Long hubDeviceId) { }
    @PostMapping("/subject/update-hub")
    public CommonResult<Boolean> updateHub(@Valid @RequestBody UpdateHub body) {
        service.updateSubjectHub(tenant(),body.subjectId(),body.hubDeviceId());return success(true);
    }
    /** [IOT-DEPLOY] 2026-11-07 member-guard unbind: delete the subject-device row (rebind = unbind then
     * assign); the App step-1 user-device association is kept. */
    public record Unassign(@NotNull @Positive Long deviceId,@NotBlank @Pattern(regexp="[a-f0-9]{32}") String subjectId) { }
    @PostMapping("/unassign")
    public CommonResult<Boolean> unassign(@Valid @RequestBody Unassign body) {
        service.unassign(tenant(),body.deviceId(),body.subjectId());return success(true);
    }
    /** [IOT-DEPLOY] 2026-11-07 member-guard devices page: IoT devices under the subject's control-hub. */
    @GetMapping("/subject/devices")
    public CommonResult<Map<String,Object>> subjectDevices(@RequestParam String subjectId,
        @RequestParam Integer pageNo,@RequestParam Integer pageSize) {
        return success(service.subjectDevices(tenant(),subjectId,pageNo,pageSize));
    }
    /** [IOT-DEPLOY] 2026-11-15 绑定弹窗模糊搜索（user rule：输入后下拉回显候选）：IoT 契约 LIKE 查询，
     * 空/超长关键字返回空列表；服务端已剥离 %/_ 通配符。 */
    @GetMapping("/device/search")
    public CommonResult<List<Map<String,Object>>> searchDevices(@RequestParam @Size(max=64) String keyword) {
        return success(service.searchDevices(tenant(),keyword));
    }
    @PostMapping("/assign")
    public CommonResult<Boolean> assign(@Valid @RequestBody Assignment body) { service.assign(tenant(),body.deviceId(),body.subjectId());return success(true); }
    @PostMapping("/grant")
    public CommonResult<Boolean> grant(@Valid @RequestBody Grant body) { service.grant(tenant(),body.subjectId(),body.memberId(),body.enabled(),body.role());return success(true); }
}
