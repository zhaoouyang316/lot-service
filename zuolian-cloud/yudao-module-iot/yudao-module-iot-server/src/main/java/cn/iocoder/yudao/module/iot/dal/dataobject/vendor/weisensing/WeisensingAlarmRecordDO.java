package cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing;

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
 * 维森告警记录 DO（iot_weisensing_alarm_record，上行告警判定入库）。
 *
 * <p>告警类型判定规则见设计 §5.3：IsBed=2→BED_ABNORMAL；Liquid 1/2→LIQUID；0x0C→CALL；
 * 0x0F→SOS；0x07 跳变→OFF_BED/ON_BED。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * verification: WeisensingUpstreamDispatcherTest（假 mapper 验证告警写入与冷却）
 */
@TableName("iot_weisensing_alarm_record")
@KeySequence("iot_weisensing_alarm_record_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeisensingAlarmRecordDO extends TenantBaseDO {

    // ---------- 告警类型（§5.3） ----------

    public static final String ALARM_TYPE_SOS = "SOS";
    public static final String ALARM_TYPE_CALL = "CALL";
    public static final String ALARM_TYPE_BED_ABNORMAL = "BED_ABNORMAL";
    public static final String ALARM_TYPE_LIQUID = "LIQUID";
    public static final String ALARM_TYPE_OFF_BED = "OFF_BED";
    public static final String ALARM_TYPE_ON_BED = "ON_BED";

    /** 未处理。 */
    public static final int HANDLE_STATUS_NONE = 0;
    /** 已处理。 */
    public static final int HANDLE_STATUS_DONE = 1;

    @TableId
    private Long id;
    private Long deviceId;
    /** 见 ALARM_TYPE_* 常量。 */
    private String alarmType;
    /** 1 普通 / 2 紧急（SOS）。 */
    private Integer alarmLevel;
    /** JSON 上下文（原始字段快照）。 */
    private String detail;
    /** 设备 TIME 字段时间。 */
    private LocalDateTime deviceTime;
    /** 0 未处理 / 1 已处理。 */
    private Integer handleStatus;
    private String handler;
    private LocalDateTime handleTime;
    private String handleRemark;
}
