package cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优血压心率记录 MySQL 存储（唯一业务存储，语义/幂等/隐私约束同 {@link IotJsyTrainingRecordDO}）。
 */
@Data
@TableName("iot_jsy_bphr_record")
public class IotJsyBpHrRecordDO extends TenantBaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long connectionId;
    private Long deviceId;
    private String deviceSn;
    private String eventId;
    private String recordId;
    private Integer uploadMethod;
    /** 左臂收缩压 mmHg。 */
    private Integer sbpLeft;
    /** 左臂舒张压 mmHg。 */
    private Integer dbpLeft;
    /** 右臂收缩压 mmHg。 */
    private Integer sbpRight;
    /** 右臂舒张压 mmHg。 */
    private Integer dbpRight;
    /** 心率 bpm。 */
    private Integer heartRate;
    private String measureTime;
    private String occurredTime;
    private Long sourceTimestamp;
    private LocalDateTime receiveTime;
}
