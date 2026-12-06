package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - 维森告警记录分页 Request VO（§8.3）")
@Data
@EqualsAndHashCode(callSuper = true)
public class WeisensingAlarmPageReqVO extends PageParam {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "告警类型：SOS/CALL/BED_ABNORMAL/LIQUID/OFF_BED/ON_BED", example = "SOS")
    private String alarmType;

    @Schema(description = "处理状态（0 未处理 / 1 已处理）", example = "0")
    private Integer handleStatus;

    @Schema(description = "创建时间范围")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;
}
