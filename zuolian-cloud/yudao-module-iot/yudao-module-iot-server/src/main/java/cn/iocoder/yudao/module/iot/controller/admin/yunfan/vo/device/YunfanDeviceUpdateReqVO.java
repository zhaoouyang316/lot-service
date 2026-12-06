package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 管理后台 - 云帆设备更新 Request VO（IMEI/产品/设备名为身份字段不可改，镜像维森 WeisensingDeviceUpdateReqVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。仅 nickname/serialNumber 走通用 update。
 */
@Schema(description = "管理后台 - 云帆设备更新 Request VO")
@Data
public class YunfanDeviceUpdateReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long id;

    @Schema(description = "备注昵称", example = "302 房间")
    private String nickname;

    @Schema(description = "设备序列号")
    private String serialNumber;
}