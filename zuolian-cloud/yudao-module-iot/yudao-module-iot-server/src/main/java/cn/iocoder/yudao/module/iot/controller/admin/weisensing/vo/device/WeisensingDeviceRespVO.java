package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 维森设备 Response VO（iot_device 联 device_info + TCP 在线，§8.1）")
@Data
public class WeisensingDeviceRespVO {

    @Schema(description = "设备编号", example = "5")
    private Long id;

    @Schema(description = "SC 编号", example = "1234567890")
    private String scCode;

    @Schema(description = "设备名称", example = "张爷爷床垫")
    private String deviceName;

    @Schema(description = "设备备注昵称")
    private String nickname;

    @Schema(description = "产品编号", example = "88")
    private Long productId;

    @Schema(description = "产品 Key")
    private String productKey;

    @Schema(description = "设备状态", example = "1")
    private Integer state;

    @Schema(description = "TCP 是否在线（当前进程会话注册表）", example = "true")
    private Boolean online;

    // ---------- device_info 上报留存（0x01/0x02） ----------

    @Schema(description = "应用版本原始值", example = "9827")
    private Integer appVersion;

    @Schema(description = "应用版本展示值", example = "v2026.11.3")
    private String appVersionText;

    @Schema(description = "Boot 版本原始值", example = "8225")
    private Integer bootVersion;

    @Schema(description = "网络类型（0 WiFi / 1 4G）", example = "0")
    private Integer networkType;

    @Schema(description = "WiFi SSID", example = "HOME")
    private String wifiSsid;

    @Schema(description = "心跳回显服务器地址（与目标不一致时后台标黄，§7.1）", example = "example.invalid")
    private String serverAddress;

    @Schema(description = "心跳回显服务器端口", example = "48092")
    private Integer serverPort;

    @Schema(description = "最后心跳时间")
    private LocalDateTime lastHeartbeatTime;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
