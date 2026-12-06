package cn.iocoder.yudao.module.iot.controller.admin.yunfan;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandGetReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandPageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandSetReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanCommandLogDO;
import cn.iocoder.yudao.module.iot.service.vendor.yunfan.YunfanCommandService;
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
 * 云帆 FDV6-W 远程命令下发（03 §9.1，get/set 命令矩阵）。下发返回 command_log 主键，前端轮询
 * /get 取终态（PENDING→SENT→SUCCESS/FAIL/TIMEOUT）；/page 供设备维护页命令日志区块（05 §1.4）。
 *
 * <p>权限串与 sql/yunfan-v1-mysql57.sql 预置菜单一致（iot:yunfan-command:set/get/query）。
 * 云帆为 MQTT 下行：Admin 任意实例提交入队，采集器 owner 实例 drain 发布（IOT-13 单一执行权）。
 * iot-server 无 app 控制器：小程序经 guard WebSocket 取实时数据，app 侧命令若需要走 guard→IoT API（阶段6/7）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
@Tag(name = "管理后台 - 云帆远程命令")
@RestController
@RequestMapping("/iot/yunfan-command")
@Validated
public class YunfanCommandController {

    @Resource
    private YunfanCommandService commandService;

    @PostMapping("/set-properties")
    @Operation(summary = "设置设备属性（下行 set，返回命令主键供轮询）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-command:set')")
    public CommonResult<Long> setProperties(@Valid @RequestBody YunfanCommandSetReqVO reqVO) {
        return success(commandService.setProperties(reqVO.getDeviceId(), reqVO.getParams()));
    }

    @PostMapping("/get-properties")
    @Operation(summary = "读取设备属性（下行 get，返回命令主键供轮询）")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-command:get')")
    public CommonResult<Long> getProperties(@Valid @RequestBody YunfanCommandGetReqVO reqVO) {
        return success(commandService.getProperties(reqVO.getDeviceId(), reqVO.getKeys()));
    }

    @GetMapping("/get")
    @Operation(summary = "获得命令日志（轮询命令结果）")
    @Parameter(name = "id", description = "命令日志编号", required = true, example = "2048")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-command:query')")
    public CommonResult<YunfanCommandRespVO> getCommand(@RequestParam("id") Long id) {
        IotYunfanCommandLogDO command = commandService.getCommand(id);
        return success(BeanUtils.toBean(command, YunfanCommandRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得命令日志分页")
    @PreAuthorize("@ss.hasPermission('iot:yunfan-command:query')")
    public CommonResult<PageResult<YunfanCommandRespVO>> getCommandPage(@Valid YunfanCommandPageReqVO pageReqVO) {
        PageResult<IotYunfanCommandLogDO> pageResult = commandService.getCommandPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, YunfanCommandRespVO.class));
    }
}