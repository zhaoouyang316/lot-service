package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森设置 WiFi IP 模式 Request VO（0x7C，§8.2）")
@Data
public class WeisensingConfigWifiIpReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "IP 模式（0 DHCP / 1 静态）", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @NotNull(message = "IP 模式不能为空")
    @Min(value = 0, message = "IP 模式必须为 0（DHCP）或 1（静态）")
    @Max(value = 1, message = "IP 模式必须为 0（DHCP）或 1（静态）")
    private Integer mode;
}
