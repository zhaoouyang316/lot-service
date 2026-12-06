package cn.iocoder.yudao.module.iot.controller.admin.ota;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceRespVO;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaDeviceService;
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
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 管理后台「OTA 增量更新」设备管理：纯读视图 + 固件登记 + 手动触发检查，不新增表、不改既有任务链路。
 */
@Tag(name = "管理后台 - IoT OTA 设备")
@RestController
@RequestMapping("/iot/ota/device")
@Validated
public class IotOtaDeviceController {

    @Resource
    private IotOtaDeviceService otaDeviceService;

    @GetMapping("/page")
    @Operation(summary = "获得 OTA 设备分页")
    @PreAuthorize("@ss.hasPermission('iot:ota-device:query')")
    public CommonResult<PageResult<IotOtaDeviceRespVO>> getOtaDevicePage(
            @Valid IotOtaDevicePageReqVO pageReqVO) {
        return success(otaDeviceService.getOtaDevicePage(pageReqVO));
    }

    @PutMapping("/update-firmware")
    @Operation(summary = "登记设备当前固件")
    @PreAuthorize("@ss.hasPermission('iot:ota-device:update')")
    public CommonResult<Boolean> updateOtaDeviceFirmware(
            @Valid @RequestBody IotOtaDeviceFirmwareUpdateReqVO updateReqVO) {
        otaDeviceService.updateOtaDeviceFirmware(updateReqVO);
        return success(true);
    }

    @PostMapping("/trigger-check")
    @Operation(summary = "触发设备 OTA 版本检查")
    @Parameter(name = "id", description = "设备编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('iot:ota-device:trigger')")
    public CommonResult<Boolean> triggerOtaDeviceCheck(@RequestParam("id") Long id) {
        otaDeviceService.triggerOtaDeviceCheck(id);
        return success(true);
    }

}
