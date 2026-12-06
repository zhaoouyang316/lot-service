package cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - IoT 三方物模型模板 Response VO")
@Data
public class IotThirdPartyModelTemplateRespVO {

    @Schema(description = "模板标识", requiredMode = Schema.RequiredMode.REQUIRED, example = "SMART_SLEEP_MONITOR")
    private String key;

    @Schema(description = "模板名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "智能睡测仪")
    private String name;

    @Schema(description = "模板版本", requiredMode = Schema.RequiredMode.REQUIRED, example = "smart-sleep-monitor-v1")
    private String version;

    @Schema(description = "属性数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    private Integer propertyCount;

    @Schema(description = "属性标识列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> identifiers;

}
