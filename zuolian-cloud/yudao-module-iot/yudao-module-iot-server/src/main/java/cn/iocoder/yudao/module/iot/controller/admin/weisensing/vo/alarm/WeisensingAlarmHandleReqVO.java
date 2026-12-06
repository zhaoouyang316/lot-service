package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.alarm;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 维森告警处理 Request VO（§8.3）")
@Data
public class WeisensingAlarmHandleReqVO {

    @Schema(description = "告警编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "告警编号不能为空")
    private Long id;

    @Schema(description = "处理备注", example = "已电话回访")
    private String handleRemark;
}
