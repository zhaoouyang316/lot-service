package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森单设备命令 Request VO（reboot/sync-time/get-info/get-state/get-onbed 共用，§8.2）")
@Data
public class WeisensingDeviceIdReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;
}
