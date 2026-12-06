package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

/**
 * 管理后台 - 云帆远程命令日志分页 Request VO（03 §9.1；镜像维森 WeisensingCommandPageReqVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 支持 deviceId 过滤，供设备维护页命令日志区块（05 §1.4）。
 */
@Schema(description = "管理后台 - 云帆远程命令日志分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class YunfanCommandPageReqVO extends PageParam {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "命令类型：get/set", example = "set")
    private String commandType;

    @Schema(description = "状态：PENDING/SENT/SUCCESS/FAIL/TIMEOUT", example = "SENT")
    private String status;

    @Schema(description = "创建时间范围")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;
}