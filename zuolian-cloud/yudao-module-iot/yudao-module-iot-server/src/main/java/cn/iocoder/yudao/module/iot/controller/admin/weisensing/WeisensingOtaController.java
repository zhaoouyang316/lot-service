package cn.iocoder.yudao.module.iot.controller.admin.weisensing;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaSessionRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaStartReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota.WeisensingOtaStartRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingOtaSessionDO;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota.WeisensingOtaSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 维森 OTA 升级任务（§8.5）：批量发起（在线直发 0x66/离线登记 PENDING）/会话查询/取消。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 维森 OTA 升级任务")
@RestController
@RequestMapping("/iot/weisensing-ota")
@Validated
public class WeisensingOtaController {

    @Resource
    private WeisensingOtaSessionService otaSessionService;

    @PostMapping("/start")
    @Operation(summary = "批量发起升级（逐台独立成败：部分失败不阻断其它，结果逐台返回）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-ota:start')")
    public CommonResult<List<WeisensingOtaStartRespVO>> startUpgrade(@Valid @RequestBody WeisensingOtaStartReqVO startReqVO) {
        return success(otaSessionService.startBatch(startReqVO.getDeviceIds(), startReqVO.getFirmwareId()));
    }

    @GetMapping("/get")
    @Operation(summary = "获得升级会话详情（进度 currentPack/totalPack）")
    @Parameter(name = "id", description = "会话编号", required = true, example = "100")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-ota:query')")
    public CommonResult<WeisensingOtaSessionRespVO> getOtaSession(@RequestParam("id") Long id) {
        WeisensingOtaSessionDO session = otaSessionService.getOtaSession(id);
        return success(BeanUtils.toBean(session, WeisensingOtaSessionRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得升级会话分页（状态过滤）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-ota:query')")
    public CommonResult<PageResult<WeisensingOtaSessionRespVO>> getOtaSessionPage(@Valid WeisensingOtaPageReqVO pageReqVO) {
        PageResult<WeisensingOtaSessionDO> pageResult = otaSessionService.getOtaSessionPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, WeisensingOtaSessionRespVO.class));
    }

    @PostMapping("/cancel")
    @Operation(summary = "取消升级（终态会话拦截；进行中会话置 CANCELLED，§6.3）")
    @Parameter(name = "id", description = "会话编号", required = true, example = "100")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-ota:cancel')")
    public CommonResult<Boolean> cancelUpgrade(@RequestParam("id") Long id) {
        otaSessionService.cancel(id);
        return success(true);
    }
}
