package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Schema(description = "管理后台 - 维森设备分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class WeisensingDevicePageReqVO extends PageParam {

    @Schema(description = "设备名称，模糊匹配", example = "张爷爷床垫")
    private String deviceName;

    @Schema(description = "SC 编号，模糊匹配", example = "1234567890")
    private String scCode;
}
