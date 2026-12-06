package cn.iocoder.yudao.module.iot.controller.admin.yunfan;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo.IotThirdPartyModelTemplateSyncRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceUpdateReqVO;
import cn.iocoder.yudao.module.iot.service.vendor.yunfan.YunfanDeviceService;
import cn.iocoder.yudao.module.iot.service.vendor.yunfan.YunfanThingModelSyncService;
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
 * 云帆 FDV6-W 设备管理（05 §1.2）。设备主档为 iot_device（device_type=0 直连，IMEI=external_device_id）。
 *
 * <p>权限串与 sql/yunfan-v1-mysql57.sql 预置菜单一致（iot:yunfan-device:create/update/delete/query）。
 * sync-model 为产品级物模型同步：标准 /iot/thing-model/sync-third-party-template 门禁 deviceType=3，
 * 云帆 deviceType=0 无法复用，故本控制器暴露 /sync-model 委托 YunfanThingModelSyncService（自补，幂等补齐），
 * 复用标准同步权限 iot:thing-model:create 与同款 RespVO（纯新增端点，不改标准控制器/SQL）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 云帆设备")
@RestController
@RequestMapping("/iot/yunfan-device")
@Validated
public class YunfanDeviceController {

    @Resource
    private YunfanDeviceService deviceService;

    @PostMapping("/create")
    @Operation(summary = "录入云帆设备（IMEI + 产品；IMEI 唯一冲突友好提示，deviceName 缺省取 IMEI）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-device:create')")
    public CommonResult<Long> createYunfanDevice(@Valid @RequestBody YunfanDeviceCreateReqVO createReqVO) {
        return success(deviceService.createYunfanDevice(createReqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "更新云帆设备（IMEI/产品/设备名为身份字段不可改）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-device:update')")
    public CommonResult<Boolean> updateYunfanDevice(@Valid @RequestBody YunfanDeviceUpdateReqVO updateReqVO) {
        deviceService.updateYunfanDevice(updateReqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除云帆设备")
    @Parameter(name = "id", description = "设备编号", required = true, example = "5")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-device:delete')")
    public CommonResult<Boolean> deleteYunfanDevice(@RequestParam("id") Long id) {
        deviceService.deleteYunfanDevice(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得云帆设备详情（在线态派生自 device.state）")
    @Parameter(name = "id", description = "设备编号", required = true, example = "5")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-device:query')")
    public CommonResult<YunfanDeviceRespVO> getYunfanDevice(@RequestParam("id") Long id) {
        return success(deviceService.getYunfanDevice(id));
    }

    @GetMapping("/page")
    @Operation(summary = "获得云帆设备分页（分类「云帆」产品过滤 + 在线态派生自 device.state）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-device:query')")
    public CommonResult<PageResult<YunfanDeviceRespVO>> getYunfanDevicePage(@Valid YunfanDevicePageReqVO pageReqVO) {
        return success(deviceService.getYunfanDevicePage(pageReqVO));
    }

    @PostMapping("/sync-model")
    @Operation(summary = "同步云帆物模型模板到产品",
            description = "云帆直连（deviceType=0 + protocolType=yunfan）专属；单模板 FALL_DETECTOR_FDV6W，只补齐缺失属性，不删除任何时序数据")
    @Parameter(name = "productId", description = "产品编号", required = true, example = "88")
    @PreAuthorize("@ss.hasPermission('iot:thing-model:create')")
    public CommonResult<IotThirdPartyModelTemplateSyncRespVO> syncModel(@RequestParam("productId") Long productId) {
        YunfanThingModelSyncService.SyncResult result = deviceService.syncModel(productId);
        return success(new IotThirdPartyModelTemplateSyncRespVO()
                .setTemplateKey(result.templateKey()).setTemplateName(result.templateName())
                .setCreatedCount(result.createdCount()).setTotalCount(result.totalCount()));
    }
}