package cn.iocoder.yudao.module.iot.controller.admin.weisensing;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwarePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwareRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware.WeisensingFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingFirmwareDO;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.ota.WeisensingFirmwareService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_FIRMWARE_FILE_INVALID;

/**
 * 维森固件管理（§8.4）：上传登记（sha256/PackNum/版本展示自动）/启停/逻辑删（被会话引用拦截）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 维森固件")
@RestController
@RequestMapping("/iot/weisensing-firmware")
@Validated
public class WeisensingFirmwareController {

    @Resource
    private WeisensingFirmwareService firmwareService;

    @PostMapping("/upload")
    @Operation(summary = "上传固件 bin（自动 sha256/PackNum/版本展示登记，ENABLED 入库）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-firmware:upload')")
    public CommonResult<Long> uploadFirmware(@RequestParam("file") MultipartFile file,
                                             @RequestParam("versionRaw") Integer versionRaw,
                                             @RequestParam(value = "packSize", required = false) Integer packSize,
                                             @RequestParam(value = "remark", required = false) String remark) {
        byte[] bin;
        try {
            bin = file.getBytes();
        } catch (IOException e) {
            throw exception(WEISENSING_FIRMWARE_FILE_INVALID);
        }
        WeisensingFirmwareDO firmware = firmwareService.register(bin, versionRaw, packSize, remark);
        return success(firmware.getId());
    }

    @GetMapping("/get")
    @Operation(summary = "获得固件详情")
    @Parameter(name = "id", description = "固件编号", required = true, example = "11")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-firmware:query')")
    public CommonResult<WeisensingFirmwareRespVO> getFirmware(@RequestParam("id") Long id) {
        WeisensingFirmwareDO firmware = firmwareService.getFirmware(id);
        return success(BeanUtils.toBean(firmware, WeisensingFirmwareRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得固件分页")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-firmware:query')")
    public CommonResult<PageResult<WeisensingFirmwareRespVO>> getFirmwarePage(@Valid WeisensingFirmwarePageReqVO pageReqVO) {
        PageResult<WeisensingFirmwareDO> pageResult = firmwareService.getFirmwarePage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, WeisensingFirmwareRespVO.class));
    }

    @PutMapping("/update")
    @Operation(summary = "更新固件（备注/启停；升级参数登记后不可变）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-firmware:update')")
    public CommonResult<Boolean> updateFirmware(@Valid @RequestBody WeisensingFirmwareUpdateReqVO updateReqVO) {
        firmwareService.updateFirmware(updateReqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除固件（逻辑删；被会话引用时拦截）")
    @Parameter(name = "id", description = "固件编号", required = true, example = "11")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-firmware:delete')")
    public CommonResult<Boolean> deleteFirmware(@RequestParam("id") Long id) {
        firmwareService.deleteFirmware(id);
        return success(true);
    }
}
