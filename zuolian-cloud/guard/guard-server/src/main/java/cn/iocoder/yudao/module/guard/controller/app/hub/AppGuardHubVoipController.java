package cn.iocoder.yudao.module.guard.controller.app.hub;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceService;
import cn.iocoder.yudao.module.guard.service.voip.GuardVoipService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.annotation.Resource;
import java.util.Map;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 中控端 VOIP 接口（X-Hub-Id 自证身份，与 H1–H7 / hub-im/token 同一信任模型）。
 *
 * <p>[IOT-DEPLOY] 2026-11-23 VOIP 设计：路径挂在 /app-api/guard/hub/** 既有 permitAll 段内
 * （X-Hub-Id 每请求解析 hub+tenant，无登录无租户头；repo 显式租户谓词）。媒体流/呼叫信令由
 * WMPF↔微信直连，本端点只做 device-info（snTicket 换取）、设备主叫上报与事件上报。
 */
@RestController
@Validated
@RequestMapping("/guard/hub/voip")
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
public class AppGuardHubVoipController {
    @Resource private GuardVoipService service;
    @Resource private GuardDeviceService deviceService;
    private GuardDeviceService.HubContext ctx(String header) {
        if (header == null || header.isBlank()) throw new ServiceException(401, "缺少X-Hub-Id请求头");
        return deviceService.hub(header);
    }
    /** 设备启动拉取：注册状态 + sn/modelId + snTicket（WMPF 设备验证；未建档懒注册幂等）。 */
    @GetMapping("/device-info")
    public CommonResult<Map<String, Object>> deviceInfo(@RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubDeviceInfo(ctx(hub)));
    }
    public record Call(@NotNull @Positive Long memberId, @NotNull @Min(1) @Max(2) Integer mediaType) { }
    /** 设备主叫上报（被叫为绑定集合内家属；返回 callId）。 */
    @PostMapping("/call")
    public CommonResult<Map<String, Object>> call(@Valid @RequestBody Call body,
            @RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubCall(ctx(hub), body.memberId(), body.mediaType()));
    }
    public record Event(@NotBlank @Pattern(regexp = "ANSWERED|HANGUP|REJECTED|CANCELLED") String event) { }
    /** 设备侧事件上报（通话须属于该设备；幂等状态机）。 */
    @PutMapping("/call/{callId}/event")
    public CommonResult<Map<String, Object>> event(@PathVariable @Pattern(regexp = "[a-f0-9]{32}") String callId,
            @Valid @RequestBody Event body, @RequestHeader("X-Hub-Id") String hub) {
        return success(service.hubEvent(ctx(hub), callId, body.event()));
    }
}
