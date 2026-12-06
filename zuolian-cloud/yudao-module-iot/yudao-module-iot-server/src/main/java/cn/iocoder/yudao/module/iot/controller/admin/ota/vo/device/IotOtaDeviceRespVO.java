package cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.dromara.core.trans.vo.VO;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - IoT OTA 设备 Response VO")
@Data
public class IotOtaDeviceRespVO implements VO {

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    private Long id;

    @Schema(description = "设备名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "0001")
    private String deviceName;

    @Schema(description = "设备备注名称", example = "张三的中控")
    private String nickname;

    @Schema(description = "设备状态", example = "1")
    private Integer state;

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "26202")
    private Long productId;

    @Schema(description = "当前固件编号", example = "2048")
    private Long currentFirmwareId;

    @Schema(description = "当前固件版本", example = "1.0.0")
    private String currentFirmwareVersion;

    @Schema(description = "产品最新固件编号", example = "2049")
    private Long latestFirmwareId;

    @Schema(description = "产品最新固件版本", example = "1.1.0")
    private String latestFirmwareVersion;

    @Schema(description = "升级状态：0 = 未登记固件、1 = 待升级、2 = 已是最新、3 = 升级中、4 = 产品无固件", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer upgradeState;

    @Schema(description = "进行中的升级记录编号", example = "1024")
    private Long recordId;

    @Schema(description = "进行中的升级任务编号", example = "2048")
    private Long recordTaskId;

    @Schema(description = "进行中的升级记录状态", example = "20")
    private Integer recordStatus;

    @Schema(description = "进行中的升级进度（百分比）", example = "60")
    private Integer recordProgress;

    @Schema(description = "进行中的升级目标固件版本", example = "1.1.0")
    private String recordTargetVersion;

    @Schema(description = "进行中的升级记录更新时间", example = "2022-07-08 07:30:00")
    private LocalDateTime recordUpdateTime;

}
