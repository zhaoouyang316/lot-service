package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理后台 - 云帆设备 Response VO（iot_device + 在线态派生自 device.state，镜像维森但无 device_info 留存）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 云帆在线由 YunfanOnlineService 维护 device.state（Redis presence + 15min 超时），故 online 直接派生自 state，
 * 无需维森式进程内 TCP SessionRegistry；FDV6-W 实时体征/跌倒经实时通道展示，不在设备列表留存。
 */
@Schema(description = "管理后台 - 云帆设备 Response VO")
@Data
public class YunfanDeviceRespVO {

    @Schema(description = "设备编号", example = "5")
    private Long id;

    @Schema(description = "设备 IMEI", example = "860000000000001")
    private String imei;

    @Schema(description = "设备名称", example = "张爷爷跌倒探测器")
    private String deviceName;

    @Schema(description = "设备备注昵称")
    private String nickname;

    @Schema(description = "产品编号", example = "88")
    private Long productId;

    @Schema(description = "产品 Key")
    private String productKey;

    @Schema(description = "设备状态（0 未激活 / 1 在线 / 2 离线）", example = "1")
    private Integer state;

    @Schema(description = "是否在线（派生自 device.state==ONLINE）", example = "true")
    private Boolean online;

    @Schema(description = "设备序列号")
    private String serialNumber;

    @Schema(description = "最后上线时间")
    private LocalDateTime onlineTime;

    @Schema(description = "最后离线时间")
    private LocalDateTime offlineTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}