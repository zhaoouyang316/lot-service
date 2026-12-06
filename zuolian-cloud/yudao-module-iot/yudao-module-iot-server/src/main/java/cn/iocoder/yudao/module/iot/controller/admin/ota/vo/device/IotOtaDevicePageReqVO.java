package cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.validation.InEnum;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaDeviceUpgradeStateEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - IoT OTA 设备分页 Request VO")
@Data
public class IotOtaDevicePageReqVO extends PageParam {

    @Schema(description = "产品编号", example = "26202")
    private Long productId;

    @Schema(description = "设备名称", example = "0001")
    private String deviceName;

    @Schema(description = "设备备注名称", example = "张三的中控")
    private String nickname;

    @Schema(description = "升级状态：0 = 未登记固件、1 = 待升级、2 = 已是最新、3 = 升级中、4 = 产品无固件", example = "1")
    @InEnum(IotOtaDeviceUpgradeStateEnum.class)
    private Integer upgradeState;

}
