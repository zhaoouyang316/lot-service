package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森设置 WiFi Request VO（0x6B，§8.2）")
@Data
public class WeisensingConfigWifiReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "WiFi SSID", requiredMode = Schema.RequiredMode.REQUIRED, example = "HOME")
    @NotEmpty(message = "WiFi SSID 不能为空")
    private String ssid;

    @Schema(description = "WiFi 密码", requiredMode = Schema.RequiredMode.REQUIRED, example = "pass1234")
    @NotEmpty(message = "WiFi 密码不能为空")
    private String password;
}
