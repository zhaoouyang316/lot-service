package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - 维森 OTA 批量发起 Request VO（§8.5）")
@Data
public class WeisensingOtaStartReqVO {

    @Schema(description = "设备编号列表（批量发起）", requiredMode = Schema.RequiredMode.REQUIRED, example = "[5, 6]")
    @NotEmpty(message = "设备编号列表不能为空")
    private List<Long> deviceIds;

    @Schema(description = "固件编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "11")
    @NotNull(message = "固件编号不能为空")
    private Long firmwareId;
}
