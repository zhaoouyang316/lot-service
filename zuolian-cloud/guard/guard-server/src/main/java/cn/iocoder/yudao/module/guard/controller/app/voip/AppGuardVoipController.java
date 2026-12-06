package cn.iocoder.yudao.module.guard.controller.app.voip;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.guard.service.voip.GuardVoipService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.*;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 家属端 VOIP 接口（member token）。
 *
 * <p>[IOT-DEPLOY] App path /app-api/guard/voip/** in integrated/standalone Guard; identity from
 * the security framework (never client-supplied). 通话发起/事件与微信 VOIP 插件配套：呼叫动作本身
 * 由插件直连微信完成，本端点只做预检、上报与记录（媒体流不经本服务）。
 */
@RestController
@Validated
@RequestMapping("/guard/voip")
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
public class AppGuardVoipController {
    @Resource private GuardVoipService service;
    private long tenant() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null || user.getTenantId() == null) throw new ServiceException(401, "请先登录");
        return user.getTenantId();
    }
    private long member() {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null) throw new ServiceException(401, "请先登录");
        if (!UserTypeEnum.MEMBER.getValue().equals(user.getUserType())) throw new ServiceException(403, "请使用会员账号");
        return user.getId();
    }
    /** 呼叫预检三查（绑定/注册/授权+BUSY）：canCall=false 时 reason 见 03 流程图 §3。 */
    @GetMapping("/precheck")
    public CommonResult<Map<String, Object>> precheck(@RequestParam @Positive Long hubDeviceId) {
        return success(service.precheck(tenant(), member(), hubDeviceId));
    }
    public record Call(@NotNull @Positive Long hubDeviceId, @NotNull @Min(1) @Max(2) Integer mediaType) { }
    /** 主叫发起上报（返回 callId；进行中 409 对方忙）。 */
    @PostMapping("/call")
    public CommonResult<Map<String, Object>> call(@Valid @RequestBody Call body) {
        return success(service.memberCall(tenant(), member(), body.hubDeviceId(), body.mediaType()));
    }
    public record Event(@NotBlank @Pattern(regexp = "ANSWERED|HANGUP|REJECTED|CANCELLED") String event) { }
    /** 通话事件上报（幂等状态机；终态后静默返回当前状态）。 */
    @PutMapping("/call/{callId}/event")
    public CommonResult<Map<String, Object>> event(@PathVariable @Pattern(regexp = "[a-f0-9]{32}") String callId,
            @Valid @RequestBody Event body) {
        return success(service.memberEvent(tenant(), member(), callId, body.event()));
    }
    public record Auth(@NotNull @Positive Long hubDeviceId, @NotNull Boolean authorized) { }
    /** 微信授权回调自报（微信侧为权威，本表镜像）。 */
    @PostMapping("/auth")
    public CommonResult<Boolean> auth(@Valid @RequestBody Auth body) {
        service.saveAuth(tenant(), member(), body.hubDeviceId(), body.authorized());
        return success(true);
    }
    /** 我的通话记录分页（status 可选：10呼叫中/20已接通/30已结束/40未接听/50已拒绝/60已取消）。 */
    @GetMapping("/call/page")
    public CommonResult<Map<String, Object>> calls(@RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize, @RequestParam(required = false) Integer status) {
        return success(service.memberCalls(tenant(), member(), pageNo, pageSize, status));
    }
    /** 我绑定中控的 VOIP 状态（注册 + 授权），呼叫入口展示用。 */
    @GetMapping("/device/list")
    public CommonResult<List<Map<String, Object>>> devices() {
        return success(service.memberDevices(tenant(), member()));
    }
}
