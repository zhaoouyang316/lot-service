package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 管理后台 - 云帆设备新增 Request VO（IMEI + 产品，镜像维森 WeisensingDeviceCreateReqVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * deviceName 可空，缺省取 IMEI（05 §1.2）；IMEI 正则与 YunfanCommandService 下发校验一致，避免录入/下发口径不一。
 */
@Schema(description = "管理后台 - 云帆设备新增 Request VO")
@Data
public class YunfanDeviceCreateReqVO {

    @Schema(description = "设备 IMEI（external_device_id 身份）", requiredMode = Schema.RequiredMode.REQUIRED, example = "860000000000001")
    @NotEmpty(message = "IMEI 不能为空")
    @Pattern(regexp = "[A-Za-z0-9_.:-]{1,128}", message = "IMEI 格式非法")
    private String imei;

    @Schema(description = "设备名称（可空，缺省取 IMEI）", example = "张爷爷跌倒探测器")
    private String deviceName;

    @Schema(description = "产品编号（须为云帆直连类型：deviceType=0 + protocolType=yunfan）", requiredMode = Schema.RequiredMode.REQUIRED, example = "88")
    @NotNull(message = "产品编号不能为空")
    private Long productId;

    @Schema(description = "备注昵称", example = "302 房间")
    private String nickname;
}