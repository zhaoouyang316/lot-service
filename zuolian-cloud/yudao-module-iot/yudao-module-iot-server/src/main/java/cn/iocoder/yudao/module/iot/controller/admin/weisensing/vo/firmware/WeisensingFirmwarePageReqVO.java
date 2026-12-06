package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Schema(description = "管理后台 - 维森固件分页 Request VO（§8.4）")
@Data
@EqualsAndHashCode(callSuper = true)
public class WeisensingFirmwarePageReqVO extends PageParam {

    @Schema(description = "版本展示值，模糊匹配", example = "v2026.11.3")
    private String versionText;

    @Schema(description = "状态：ENABLED/DISABLED", example = "ENABLED")
    private String status;
}
