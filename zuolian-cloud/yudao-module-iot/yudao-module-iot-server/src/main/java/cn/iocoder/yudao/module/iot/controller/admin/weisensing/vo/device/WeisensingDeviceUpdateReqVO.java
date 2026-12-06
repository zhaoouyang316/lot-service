package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森设备更新 Request VO（名称/产品/SC 为身份字段不可改，§8.1）")
@Data
public class WeisensingDeviceUpdateReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long id;

    @Schema(description = "备注昵称", example = "302 房间")
    private String nickname;

    @Schema(description = "设备序列号")
    private String serialNumber;
}
