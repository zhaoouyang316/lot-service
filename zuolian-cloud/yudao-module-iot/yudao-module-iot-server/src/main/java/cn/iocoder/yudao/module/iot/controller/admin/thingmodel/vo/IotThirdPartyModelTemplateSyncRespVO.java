package cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - IoT 三方物模型模板同步 Response VO")
@Data
public class IotThirdPartyModelTemplateSyncRespVO {

    @Schema(description = "模板标识", requiredMode = Schema.RequiredMode.REQUIRED, example = "SMART_SLEEP_MONITOR")
    private String templateKey;

    @Schema(description = "模板名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "智能睡测仪")
    private String templateName;

    @Schema(description = "本次新建的物模型数量；已存在的属性不会重复创建", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    private Integer createdCount;

    @Schema(description = "同步后的物模型总数", requiredMode = Schema.RequiredMode.REQUIRED, example = "5")
    private Integer totalCount;

}
