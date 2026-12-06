package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理后台 - 云帆远程命令日志 Response VO（轮询命令结果用，03 §9.1；镜像维森 WeisensingCommandRespVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 状态机 PENDING→SENT→SUCCESS/FAIL/TIMEOUT；前端下发后轮询 /get 取终态。
 */
@Schema(description = "管理后台 - 云帆远程命令日志 Response VO")
@Data
public class YunfanCommandRespVO {

    @Schema(description = "命令日志编号（下发接口返回值，供轮询）", example = "2048")
    private Long id;

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "设备 IMEI", example = "860123456789012")
    private String imei;

    @Schema(description = "命令类型：get/set", example = "set")
    private String commandType;

    @Schema(description = "请求属性键 JSON 数组")
    private String requestKeys;

    @Schema(description = "下行厂商报文")
    private String payload;

    @Schema(description = "状态：PENDING/SENT/SUCCESS/FAIL/TIMEOUT", example = "SENT")
    private String status;

    @Schema(description = "响应原文")
    private String response;

    @Schema(description = "失败原因")
    private String errorMsg;

    @Schema(description = "发布时间")
    private LocalDateTime sentAt;

    @Schema(description = "响应时间")
    private LocalDateTime respondedAt;

    @Schema(description = "超时时间")
    private LocalDateTime timeoutAt;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}