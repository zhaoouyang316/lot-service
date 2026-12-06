package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Schema(description = "管理后台 - 维森设备新增 Request VO（SC + 产品，§8.1）")
@Data
public class WeisensingDeviceCreateReqVO {

    @Schema(description = "SC 编号（4B 小端无符号十进制，1~10 位数字）", requiredMode = Schema.RequiredMode.REQUIRED, example = "1234567890")
    @NotEmpty(message = "SC 编号不能为空")
    @Pattern(regexp = "\\d{1,10}", message = "SC 编号必须是 1~10 位数字")
    private String sc;

    @Schema(description = "设备名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "张爷爷床垫")
    @NotEmpty(message = "设备名称不能为空")
    private String deviceName;

    @Schema(description = "产品编号（须为三方设备类型）", requiredMode = Schema.RequiredMode.REQUIRED, example = "88")
    @NotNull(message = "产品编号不能为空")
    private Long productId;

    @Schema(description = "备注昵称", example = "302 房间")
    private String nickname;
}
