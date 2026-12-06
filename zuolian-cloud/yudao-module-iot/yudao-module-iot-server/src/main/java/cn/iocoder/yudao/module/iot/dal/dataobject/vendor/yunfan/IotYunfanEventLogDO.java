package cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 云帆设备动作事件日志 DO（iot_yunfan_event_log，告警类事件跳变审计，yunfan-eventlog-v1 SQL）。
 *
 * <p>采集器收到 {@code fallStatus / askForHelp / residentStatus} 0→1 跳变时写一行：
 * 联调期验证「推送数据 → 动作 → 落库」全链路，运行期作事件审计。纯新增旁路日志，
 * 不替代 guard_fall_alert（告警业务表，guard 模块所有），不参与告警推送判断（IOT-03）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * state: 事件为已发生事实（只插入不改）；跳变前值外置 Redis（IOT-12），重启不丢不重
 * idempotency: event_id UUID 唯一键 DB 兜底；跳变检测 Redis 前值防持续=1 重复记录
 * verification: YunfanEventLogServiceTest（跳变/持续/回落再触发/开关/分页）
 */
@TableName("iot_yunfan_event_log")
@KeySequence("iot_yunfan_event_log_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IotYunfanEventLogDO extends TenantBaseDO {

    // ---------- 动作类型（04 §3 alertType 对齐；一期 FALL，HELP/RESIDENT 预留启用） ----------
    /** 跌倒（fallStatus 0→1）。 */
    public static final String EVENT_FALL = "FALL";
    /** 语音呼救（askForHelp 0→1）。 */
    public static final String EVENT_HELP = "HELP";
    /** 静止驻留（residentStatus 0→1）。 */
    public static final String EVENT_RESIDENT = "RESIDENT";

    @TableId
    private Long id;
    /** 平台设备 iot_device.id。 */
    private Long deviceId;
    /** 设备标识（external_device_id，topic MAC 段）。 */
    private String imei;
    /** 事件 UUID（采集器生成，DB 唯一键幂等兜底）。 */
    private String eventId;
    /** FALL/HELP/RESIDENT。 */
    private String eventType;
    /** 触发属性名：fallStatus/askForHelp/residentStatus。 */
    private String eventKey;
    /** 触发值（当前值，恒 "1"）。 */
    private String eventValue;
    /** 跳变前值（"0"=正常回落后再触发；NULL=首次上报无前值）。 */
    private String prevValue;
    /** 触发报文 params 原文（JSON，≤2048）。 */
    private String params;
    /** 采集器接收时间。 */
    private LocalDateTime receivedAt;
}
