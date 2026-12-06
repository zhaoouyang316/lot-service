package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 维森 OTA 升级会话 Response VO（进度 currentPack/totalPack，§8.5）")
@Data
public class WeisensingOtaSessionRespVO {

    @Schema(description = "会话编号", example = "100")
    private Long id;

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "固件编号", example = "11")
    private Long firmwareId;

    @Schema(description = "触发方式（MANUAL 后台 / DEVICE 设备 0x0B）", example = "MANUAL")
    private String triggerMode;

    @Schema(description = "状态", example = "TRANSFERRING")
    private String status;

    @Schema(description = "当前包（-1 尚未应答）", example = "12")
    private Integer currentPack;

    @Schema(description = "总包数", example = "33")
    private Integer totalPack;

    @Schema(description = "重试次数", example = "0")
    private Integer retryCount;

    @Schema(description = "开始时间")
    private LocalDateTime startTime;

    @Schema(description = "结束时间")
    private LocalDateTime finishTime;

    @Schema(description = "失败原因")
    private String error;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
