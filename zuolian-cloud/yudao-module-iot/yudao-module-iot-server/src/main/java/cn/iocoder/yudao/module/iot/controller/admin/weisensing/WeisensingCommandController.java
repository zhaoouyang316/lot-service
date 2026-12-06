package cn.iocoder.yudao.module.iot.controller.admin.weisensing;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingCommandPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingCommandRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingConfigServerReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingConfigWifiIpReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingConfigWifiReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command.WeisensingDeviceIdReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingCommandLogDO;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.WeisensingCommandService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 维森远程命令下发（§8.2，命令矩阵 §4.3）。全部命令返回 command_log 主键，前端轮询
 * get 接口取终态（PENDING→SENT→ACKED/TIMEOUT/FAILED，§5.5）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 维森远程命令")
@RestController
@RequestMapping("/iot/weisensing-command")
@Validated
public class WeisensingCommandController {

    @Resource
    private WeisensingCommandService commandService;

    @PostMapping("/reboot")
    @Operation(summary = "重启设备（0x75，OTA 互斥命令）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> reboot(@Valid @RequestBody WeisensingDeviceIdReqVO reqVO) {
        return success(commandService.reboot(reqVO.getDeviceId()));
    }

    @PostMapping("/sync-time")
    @Operation(summary = "时间同步（0x64 同步命令下发）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> syncTime(@Valid @RequestBody WeisensingDeviceIdReqVO reqVO) {
        return success(commandService.timeSync(reqVO.getDeviceId()));
    }

    @PostMapping("/get-info")
    @Operation(summary = "查询设备信息（0x61，应答 0x01）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> getInfo(@Valid @RequestBody WeisensingDeviceIdReqVO reqVO) {
        return success(commandService.queryDeviceInfo(reqVO.getDeviceId()));
    }

    @PostMapping("/get-state")
    @Operation(summary = "查询设备状态（0x62，应答 0x02）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> getState(@Valid @RequestBody WeisensingDeviceIdReqVO reqVO) {
        return success(commandService.queryDeviceState(reqVO.getDeviceId()));
    }

    @PostMapping("/get-onbed")
    @Operation(summary = "查询在离床（0x6C）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> getOnbed(@Valid @RequestBody WeisensingDeviceIdReqVO reqVO) {
        return success(commandService.queryBedState(reqVO.getDeviceId()));
    }

    @PostMapping("/config-server")
    @Operation(summary = "改配服务器指向（0x6A，OTA 互斥命令；断连视为成功，§5.5）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> configServer(@Valid @RequestBody WeisensingConfigServerReqVO reqVO) {
        return success(commandService.setServerAddress(reqVO.getDeviceId(), reqVO.getHost(), reqVO.getPort()));
    }

    @PostMapping("/config-wifi")
    @Operation(summary = "改配 WiFi（0x6B，OTA 互斥命令）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> configWifi(@Valid @RequestBody WeisensingConfigWifiReqVO reqVO) {
        return success(commandService.setWifi(reqVO.getDeviceId(), reqVO.getSsid(), reqVO.getPassword()));
    }

    @PostMapping("/config-wifi-ip")
    @Operation(summary = "设置 WiFi IP 模式（0x7C，OTA 互斥命令）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:send')")
    public CommonResult<Long> configWifiIp(@Valid @RequestBody WeisensingConfigWifiIpReqVO reqVO) {
        return success(commandService.setIpMode(reqVO.getDeviceId(), reqVO.getMode()));
    }

    @GetMapping("/get")
    @Operation(summary = "获得命令日志（轮询命令结果）")
    @Parameter(name = "id", description = "命令日志编号", required = true, example = "2048")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:query')")
    public CommonResult<WeisensingCommandRespVO> getCommand(@RequestParam("id") Long id) {
        WeisensingCommandLogDO command = commandService.getCommand(id);
        return success(BeanUtils.toBean(command, WeisensingCommandRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得命令日志分页")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-command:query')")
    public CommonResult<PageResult<WeisensingCommandRespVO>> getCommandPage(@Valid WeisensingCommandPageReqVO pageReqVO) {
        PageResult<WeisensingCommandLogDO> pageResult = commandService.getCommandPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, WeisensingCommandRespVO.class));
    }
}
