package cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT OTA 设备登记固件 Request VO")
@Data
public class IotOtaDeviceFirmwareUpdateReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "固件编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "2048")
    @NotNull(message = "固件编号不能为空")
    private Long firmwareId;

}
