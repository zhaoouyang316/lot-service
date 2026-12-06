package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 管理后台 - 云帆读取设备属性 Request VO（下行 get，03 §9.1）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * keys 须为模板可读属性，由 YunfanCommandService 业务层校验。
 */
@Schema(description = "管理后台 - 云帆读取设备属性 Request VO（下行 get）")
@Data
public class YunfanCommandGetReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "读取属性键（须为模板可读属性）",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "[\"installHeight\",\"fallSwitch\"]")
    @NotEmpty(message = "读取属性键不能为空")
    private List<String> keys;
}