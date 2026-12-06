package cn.iocoder.yudao.module.iot.controller.admin.yunfan;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog.YunfanEventLogPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog.YunfanEventLogRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanEventLogDO;
import cn.iocoder.yudao.module.iot.service.vendor.yunfan.YunfanEventLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 云帆 FDV6-W 动作事件日志查询（yunfan-eventlog-v1）：/page 供设备维护页「事件日志」页签。
 *
 * <p>事件由采集器落库（FALL/HELP/RESIDENT 跳变），此处只读分页；权限串与
 * sql/yunfan-eventlog-v1-mysql57.sql 预置按钮一致（iot:yunfan-event-log:query）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 云帆动作事件日志")
@RestController
@RequestMapping("/iot/yunfan-event-log")
@Validated
public class YunfanEventLogController {

    @Resource
    private YunfanEventLogService eventLogService;

    @GetMapping("/page")
    @Operation(summary = "获得动作事件日志分页（FALL跌倒/HELP呼救/RESIDENT静止驻留跳变）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-event-log:query')")
    public CommonResult<PageResult<YunfanEventLogRespVO>> getEventLogPage(
            @Valid YunfanEventLogPageReqVO pageReqVO) {
        PageResult<IotYunfanEventLogDO> pageResult = eventLogService.getEventLogPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, YunfanEventLogRespVO.class));
    }
}
