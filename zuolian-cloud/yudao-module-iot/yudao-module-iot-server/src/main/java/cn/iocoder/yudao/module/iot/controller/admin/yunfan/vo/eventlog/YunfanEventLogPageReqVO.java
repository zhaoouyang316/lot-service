package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

/**
 * 管理后台 - 云帆动作事件日志分页 Request VO（镜像 YunfanCommandPageReqVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 支持 deviceId / eventType 过滤，供设备维护页「事件日志」页签。
 */
@Schema(description = "管理后台 - 云帆动作事件日志分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class YunfanEventLogPageReqVO extends PageParam {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "动作类型：FALL/HELP/RESIDENT", example = "FALL")
    private String eventType;

    @Schema(description = "创建时间范围")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;
}
