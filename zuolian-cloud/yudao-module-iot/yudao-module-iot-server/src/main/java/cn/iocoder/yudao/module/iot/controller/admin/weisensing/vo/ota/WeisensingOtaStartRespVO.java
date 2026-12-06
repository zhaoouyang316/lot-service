package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - 维森 OTA 单设备发起结果 VO（批量发起逐台结果，§8.5）")
@Data
public class WeisensingOtaStartRespVO {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "会话编号（失败为 null）", example = "100")
    private Long sessionId;

    @Schema(description = "是否发起成功", example = "true")
    private Boolean success;

    @Schema(description = "失败原因（如：升级会话进行中）")
    private String errorMessage;
}
