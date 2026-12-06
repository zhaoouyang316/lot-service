package cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT 三方物模型模板同步 Request VO")
@Data
public class IotThirdPartyModelTemplateSyncReqVO {

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "产品编号不能为空")
    private Long productId;

    @Schema(description = "模板标识", requiredMode = Schema.RequiredMode.REQUIRED, example = "SMART_SLEEP_MONITOR")
    @NotEmpty(message = "物模型模板不能为空")
    private String templateKey;

}
