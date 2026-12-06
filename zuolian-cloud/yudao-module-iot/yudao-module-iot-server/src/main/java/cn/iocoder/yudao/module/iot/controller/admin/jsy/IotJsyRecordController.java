package cn.iocoder.yudao.module.iot.controller.admin.jsy;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.jsy.vo.IotJsyRecordRespVOs;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyBpHrRecordDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotJsyTrainingRecordDO;
import cn.iocoder.yudao.module.iot.service.thirdparty.jsy.IotJsyRecordQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优测量记录查询（设备详情页「测量记录」tab；纯只读，直接查 IoT 自有 MySQL 表，IOT-02/03）。
 * 权限沿用 iot:device:query（设备维度的数据，不新增菜单权限；如后续需独立管控再拆分）。
 * 设计依据：后台管理-设备详情页设计.md §5；验证：mvn test Jsy 系列单测 + 页面联调。
 */
@Tag(name = "管理后台 - 及时优测量记录")
@RestController
@RequestMapping("/iot/jsy/record")
@Validated
public class IotJsyRecordController {

    @Resource
    private IotJsyRecordQueryService queryService;

    @GetMapping("/latest")
    @Operation(summary = "获得设备最新测量（概览卡）")
    @Parameter(name = "deviceId", description = "设备编号", required = true)
    @PreAuthorize("@ss.hasPermission('iot:device:query')")
    public CommonResult<IotJsyRecordRespVOs.Latest> getLatest(@RequestParam("deviceId") Long deviceId) {
        IotJsyRecordRespVOs.Latest result = new IotJsyRecordRespVOs.Latest();
        IotJsyTrainingRecordDO training = queryService.getLatestTraining(deviceId);
        IotJsyBpHrRecordDO bphr = queryService.getLatestBpHr(deviceId);
        result.setTraining(BeanUtils.toBean(training, IotJsyRecordRespVOs.TrainingRecord.class));
        result.setBphr(BeanUtils.toBean(bphr, IotJsyRecordRespVOs.BpHrRecord.class));
        return success(result);
    }

    @GetMapping("/training/page")
    @Operation(summary = "获得训练记录分页")
    @Parameter(name = "deviceId", description = "设备编号", required = true)
    @PreAuthorize("@ss.hasPermission('iot:device:query')")
    public CommonResult<PageResult<IotJsyRecordRespVOs.TrainingRecord>> getTrainingPage(
            @Validated PageParam pageParam, @RequestParam("deviceId") Long deviceId) {
        PageResult<IotJsyTrainingRecordDO> pageResult = queryService.getTrainingPage(deviceId, pageParam);
        return success(BeanUtils.toBean(pageResult, IotJsyRecordRespVOs.TrainingRecord.class));
    }

    @GetMapping("/bp-hr/page")
    @Operation(summary = "获得血压心率记录分页")
    @Parameter(name = "deviceId", description = "设备编号", required = true)
    @PreAuthorize("@ss.hasPermission('iot:device:query')")
    public CommonResult<PageResult<IotJsyRecordRespVOs.BpHrRecord>> getBpHrPage(
            @Validated PageParam pageParam, @RequestParam("deviceId") Long deviceId) {
        PageResult<IotJsyBpHrRecordDO> pageResult = queryService.getBpHrPage(deviceId, pageParam);
        return success(BeanUtils.toBean(pageResult, IotJsyRecordRespVOs.BpHrRecord.class));
    }
}
