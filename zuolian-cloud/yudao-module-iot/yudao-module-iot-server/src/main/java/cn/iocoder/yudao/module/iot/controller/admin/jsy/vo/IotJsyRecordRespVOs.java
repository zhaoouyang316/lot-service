package cn.iocoder.yudao.module.iot.controller.admin.jsy.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优测量记录响应 VO（设备详情页「测量记录」tab；列名与 MySQL 表一致，不含 mobile/userName，Q7）。
 * 设计依据：后台管理-设备详情页设计.md §3/§4。
 */
public class IotJsyRecordRespVOs {

    @Data
    @Schema(description = "管理后台 - 及时优训练记录")
    public static class TrainingRecord {

        @Schema(description = "编号")
        private Long id;

        @Schema(description = "设备编号")
        private Long deviceId;

        @Schema(description = "设备 SN")
        private String deviceSn;

        @Schema(description = "供应商记录号")
        private String recordId;

        @Schema(description = "事件号")
        private String eventId;

        @Schema(description = "上报方式：1=WiFi 直连 2=蓝牙代理")
        private Integer uploadMethod;

        @Schema(description = "训练压力")
        private Double pressure;

        @Schema(description = "训练时长（分钟）")
        private Double trainDuration;

        @Schema(description = "训练模式")
        private String mode;

        @Schema(description = "训练方案")
        private String program;

        @Schema(description = "训练状态：OK/STOP/EE1/EE2")
        private String trainState;

        @Schema(description = "开始时间")
        private String startTime;

        @Schema(description = "结束时间")
        private String endTime;

        @Schema(description = "事件发生时间")
        private String occurredTime;

        @Schema(description = "接收时间")
        private LocalDateTime receiveTime;
    }

    @Data
    @Schema(description = "管理后台 - 及时优血压心率记录")
    public static class BpHrRecord {

        @Schema(description = "编号")
        private Long id;

        @Schema(description = "设备编号")
        private Long deviceId;

        @Schema(description = "设备 SN")
        private String deviceSn;

        @Schema(description = "供应商记录号")
        private String recordId;

        @Schema(description = "事件号")
        private String eventId;

        @Schema(description = "上报方式：1=WiFi 直连 2=蓝牙代理")
        private Integer uploadMethod;

        @Schema(description = "左臂收缩压（mmHg）")
        private Integer sbpLeft;

        @Schema(description = "左臂舒张压（mmHg）")
        private Integer dbpLeft;

        @Schema(description = "右臂收缩压（mmHg）")
        private Integer sbpRight;

        @Schema(description = "右臂舒张压（mmHg）")
        private Integer dbpRight;

        @Schema(description = "心率（bpm）")
        private Integer heartRate;

        @Schema(description = "测量时间")
        private String measureTime;

        @Schema(description = "事件发生时间")
        private String occurredTime;

        @Schema(description = "接收时间")
        private LocalDateTime receiveTime;
    }

    @Data
    @Schema(description = "管理后台 - 及时优最新测量（设备详情概览卡）")
    public static class Latest {

        @Schema(description = "最近一次训练记录；无数据时为 null")
        private TrainingRecord training;

        @Schema(description = "最近一次血压心率记录；无数据时为 null")
        private BpHrRecord bphr;
    }
}
