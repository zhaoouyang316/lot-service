package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.ota;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Schema(description = "管理后台 - 维森 OTA 升级会话分页 Request VO（§8.5）")
@Data
@EqualsAndHashCode(callSuper = true)
public class WeisensingOtaPageReqVO extends PageParam {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "固件编号", example = "11")
    private Long firmwareId;

    @Schema(description = "状态：PENDING/ANNOUNCED/TRANSFERRING/COMPLETE/VERIFIED/CANCELLED/FAILED", example = "TRANSFERRING")
    private String status;
}
