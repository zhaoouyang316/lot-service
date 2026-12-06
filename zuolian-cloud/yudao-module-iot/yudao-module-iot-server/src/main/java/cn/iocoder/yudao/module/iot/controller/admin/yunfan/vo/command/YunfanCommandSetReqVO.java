package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

/**
 * 管理后台 - 云帆设置设备属性 Request VO（下行 set，03 §9.1）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * params 键值域由 YunfanCommandService 按模板 rw 属性校验（业务层成立，不只靠 Controller 注解）。
 */
@Schema(description = "管理后台 - 云帆设置设备属性 Request VO（下行 set）")
@Data
public class YunfanCommandSetReqVO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    @Schema(description = "属性键值（键须为模板 rw 属性，值须在值域内）",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "{\"installHeight\":150,\"fallSwitch\":1}")
    @NotEmpty(message = "设置属性不能为空")
    private Map<String, Object> params;
}