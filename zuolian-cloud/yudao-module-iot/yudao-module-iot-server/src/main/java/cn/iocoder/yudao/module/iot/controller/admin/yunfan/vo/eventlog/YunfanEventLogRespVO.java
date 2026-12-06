package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理后台 - 云帆动作事件日志 Response VO（镜像 YunfanCommandRespVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 事件为已发生事实，只读展示；params 为触发报文原文（JSON 字符串）。
 */
@Schema(description = "管理后台 - 云帆动作事件日志 Response VO")
@Data
public class YunfanEventLogRespVO {

    @Schema(description = "事件日志编号", example = "2048")
    private Long id;

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "设备标识", example = "701D080A07A5")
    private String imei;

    @Schema(description = "事件 UUID")
    private String eventId;

    @Schema(description = "动作类型：FALL(跌倒)/HELP(呼救)/RESIDENT(静止驻留)", example = "FALL")
    private String eventType;

    @Schema(description = "触发属性名", example = "fallStatus")
    private String eventKey;

    @Schema(description = "触发值", example = "1")
    private String eventValue;

    @Schema(description = "跳变前值（null=首次上报无前值）", example = "0")
    private String prevValue;

    @Schema(description = "触发报文 params 原文（JSON）")
    private String params;

    @Schema(description = "采集器接收时间")
    private LocalDateTime receivedAt;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
