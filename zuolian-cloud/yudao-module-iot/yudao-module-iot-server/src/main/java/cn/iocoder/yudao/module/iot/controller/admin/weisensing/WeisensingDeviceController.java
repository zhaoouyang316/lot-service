package cn.iocoder.yudao.module.iot.controller.admin.weisensing;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceUpdateReqVO;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.WeisensingDeviceService;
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
 * 维森设备管理（§8.1）。设备主档为 iot_device（device_type=0 直连设备，SC=external_device_id）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 维森设备")
@RestController
@RequestMapping("/iot/weisensing-device")
@Validated
public class WeisensingDeviceController {

    @Resource
    private WeisensingDeviceService deviceService;

    @PostMapping("/create")
    @Operation(summary = "录入维森设备（SC + 产品；SC 唯一冲突友好提示）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:create')")
    public CommonResult<Long> createWeisensingDevice(@Valid @RequestBody WeisensingDeviceCreateReqVO createReqVO) {
        return success(deviceService.createWeisensingDevice(createReqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "更新维森设备（名称/产品/SC 为身份字段不可改）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:update')")
    public CommonResult<Boolean> updateWeisensingDevice(@Valid @RequestBody WeisensingDeviceUpdateReqVO updateReqVO) {
        deviceService.updateWeisensingDevice(updateReqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除维森设备")
    @Parameter(name = "id", description = "设备编号", required = true, example = "5")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:delete')")
    public CommonResult<Boolean> deleteWeisensingDevice(@RequestParam("id") Long id) {
        deviceService.deleteWeisensingDevice(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得维森设备详情（联 device_info 上报留存）")
    @Parameter(name = "id", description = "设备编号", required = true, example = "5")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:query')")
    public CommonResult<WeisensingDeviceRespVO> getWeisensingDevice(@RequestParam("id") Long id) {
        return success(deviceService.getWeisensingDevice(id));
    }

    @GetMapping("/page")
    @Operation(summary = "获得维森设备分页（联 device_info + TCP 在线）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:query')")
    public CommonResult<PageResult<WeisensingDeviceRespVO>> getWeisensingDevicePage(@Valid WeisensingDevicePageReqVO pageReqVO) {
        return success(deviceService.getWeisensingDevicePage(pageReqVO));
    }

    @GetMapping("/online")
    @Operation(summary = "获得当前 TCP 在线维森设备列表")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-device:query')")
    public CommonResult<List<WeisensingDeviceRespVO>> getOnlineDevices() {
        return success(deviceService.getOnlineDevices());
    }
}
