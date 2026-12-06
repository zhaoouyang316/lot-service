package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森固件更新 Request VO（备注/启停，§8.4）")
@Data
public class WeisensingFirmwareUpdateReqVO {

    @Schema(description = "固件编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "11")
    @NotNull(message = "固件编号不能为空")
    private Long id;

    @Schema(description = "状态：ENABLED/DISABLED（停用后不可发起新升级）", example = "DISABLED")
    private String status;

    @Schema(description = "备注")
    private String remark;
}
