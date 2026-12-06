package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森设置服务器地址 Request VO（0x6A，§8.2）")
@Data
public class WeisensingConfigServerReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "服务器地址（域名或 IP）", requiredMode = Schema.RequiredMode.REQUIRED, example = "example.invalid")
    @NotEmpty(message = "服务器地址不能为空")
    private String host;

    @Schema(description = "服务器端口", requiredMode = Schema.RequiredMode.REQUIRED, example = "48092")
    @NotNull(message = "服务器端口不能为空")
    @Min(value = 1, message = "端口必须在 1~65535")
    @Max(value = 65535, message = "端口必须在 1~65535")
    private Integer port;
}
