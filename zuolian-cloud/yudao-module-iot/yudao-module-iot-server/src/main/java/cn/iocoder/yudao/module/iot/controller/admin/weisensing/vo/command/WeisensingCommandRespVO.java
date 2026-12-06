package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 维森远程命令日志 Response VO（轮询命令结果用，§8.2）")
@Data
public class WeisensingCommandRespVO {

    @Schema(description = "命令日志编号（下发接口返回值，供轮询）", example = "2048")
    private Long id;

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "命令码十进制", example = "106")
    private Integer command;

    @Schema(description = "命令名", example = "设置服务器地址")
    private String commandName;

    @Schema(description = "下行 DATA 十六进制")
    private String payloadHex;

    @Schema(description = "状态", example = "ACKED")
    private String status;

    @Schema(description = "错误信息（含断连旁证备注）")
    private String error;

    @Schema(description = "应答 DATA 十六进制")
    private String ackPayloadHex;

    @Schema(description = "应答时间")
    private LocalDateTime ackTime;

    @Schema(description = "重试次数", example = "0")
    private Integer retryCount;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
