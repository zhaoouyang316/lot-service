package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 维森告警记录 Response VO（§8.3）")
@Data
public class WeisensingAlarmRespVO {

    @Schema(description = "告警编号", example = "1024")
    private Long id;

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "告警类型", example = "SOS")
    private String alarmType;

    @Schema(description = "告警级别（1 普通 / 2 紧急）", example = "2")
    private Integer alarmLevel;

    @Schema(description = "告警上下文 JSON")
    private String detail;

    @Schema(description = "设备时间")
    private LocalDateTime deviceTime;

    @Schema(description = "处理状态（0 未处理 / 1 已处理）", example = "0")
    private Integer handleStatus;

    @Schema(description = "处理人")
    private String handler;

    @Schema(description = "处理时间")
    private LocalDateTime handleTime;

    @Schema(description = "处理备注")
    private String handleRemark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
