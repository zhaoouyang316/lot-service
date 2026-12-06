package cn.iocoder.yudao.module.iot.controller.admin.weisensing;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmHandleReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm.WeisensingAlarmRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingAlarmRecordDO;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.WeisensingAlarmRecordService;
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
 * 维森告警记录（§8.3）。写入侧为上行分发器（0x0C/0x0F/体征/在离床判定 + 冷却）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 维森告警记录")
@RestController
@RequestMapping("/iot/weisensing-alarm")
@Validated
public class WeisensingAlarmRecordController {

    @Resource
    private WeisensingAlarmRecordService alarmRecordService;

    @GetMapping("/get")
    @Operation(summary = "获得告警记录")
    @Parameter(name = "id", description = "告警编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-alarm:query')")
    public CommonResult<WeisensingAlarmRespVO> getAlarm(@RequestParam("id") Long id) {
        WeisensingAlarmRecordDO alarm = alarmRecordService.getAlarm(id);
        return success(BeanUtils.toBean(alarm, WeisensingAlarmRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得告警记录分页")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-alarm:query')")
    public CommonResult<PageResult<WeisensingAlarmRespVO>> getAlarmPage(@Valid WeisensingAlarmPageReqVO pageReqVO) {
        PageResult<WeisensingAlarmRecordDO> pageResult = alarmRecordService.getAlarmPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, WeisensingAlarmRespVO.class));
    }

    @PutMapping("/handle")
    @Operation(summary = "处理告警（处理人/时间/备注闭环）")
    @PreAuthorize("@ss.hasPermission('iot:weisensing-alarm:handle')")
    public CommonResult<Boolean> handleAlarm(@Valid @RequestBody WeisensingAlarmHandleReqVO handleReqVO) {
        alarmRecordService.handleAlarm(handleReqVO);
        return success(true);
    }
}
