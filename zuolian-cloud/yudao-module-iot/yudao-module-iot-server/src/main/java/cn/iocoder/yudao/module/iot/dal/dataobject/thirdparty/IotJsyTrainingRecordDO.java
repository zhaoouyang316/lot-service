package cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优训练记录 MySQL 存储（2026-11-26 用户定案：**不入 TDengine，MySQL 为唯一业务存储**）。
 * 语义：低频事件型数据直查 MySQL（guard P3 经 API 读取，IOT-03）；
 * 幂等：uk_record(record_id) 唯一键防「回调+补偿」双通道重复，DuplicateKey 视为已入库；
 * 隐私：mobile/userName 不入库（Q7 红线）；
 * 验证：JsyCallbackProcessor 处理链插入 + 双通道幂等；表由增量脚本创建。
 */
@Data
@TableName("iot_jsy_training_record")
public class IotJsyTrainingRecordDO extends TenantBaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;

    /** iot_third_party_connection.id（adapterType=jsy）。 */
    private Long connectionId;
    /** iot_device.id（三方设备 deviceType=3）。 */
    private Long deviceId;
    /** 设备 SN（externalDeviceId）。 */
    private String deviceSn;
    /** 回调 eventId / 补偿通道 inc-{recordId}。 */
    private String eventId;
    /** 供应商记录 ID（超长时为空）。 */
    private String recordId;
    /** 1=WiFi 直连 2=蓝牙代理。 */
    private Integer uploadMethod;
    private Double pressure;
    /** 训练时长（分钟；物模型标识符 trainDuration，避 TDengine 保留字）。 */
    private Double trainDuration;
    private String mode;
    private String program;
    /** OK/STOP/EE1/EE2（v1.1 后枚举待对方确认）。 */
    private String trainState;
    private String startTime;
    private String endTime;
    /** 事件发生时间（字符串，GMT+8）。 */
    private String occurredTime;
    /** 事件发生时间（毫秒）。 */
    private Long sourceTimestamp;
    /** 我方接收时间。 */
    private LocalDateTime receiveTime;
}
