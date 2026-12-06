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
 * 维森 OTA 升级会话 DO（iot_weisensing_ota_session，状态机 §6.3）。
 *
 * <p>状态流转：PENDING → ANNOUNCED → TRANSFERRING → COMPLETE → VERIFIED（或 CANCELLED/FAILED 终态）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingFirmwareDO（m1-7）
 * verification: WeisensingCommandServiceTest（互斥门禁查询）/ m1-7 OTA 会话测试
 */
@TableName("iot_weisensing_ota_session")
@KeySequence("iot_weisensing_ota_session_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeisensingOtaSessionDO extends TenantBaseDO {

    // ---------- 状态（§6.3） ----------

    /** 已创建待触发（0x0B 询问或在线直发 0x66）。 */
    public static final String STATUS_PENDING = "PENDING";
    /** 已发 0x66，等首个 0x0A。 */
    public static final String STATUS_ANNOUNCED = "ANNOUNCED";
    /** 0x68 传输中。 */
    public static final String STATUS_TRANSFERRING = "TRANSFERRING";
    /** 最后包应答完成，设备即将重启。 */
    public static final String STATUS_COMPLETE = "COMPLETE";
    /** 重连后版本匹配确认（终态）。 */
    public static final String STATUS_VERIFIED = "VERIFIED";
    /** 人工取消（终态；拼写对齐建表 SQL/设计 §6.3 的 CANCELLED）。 */
    public static final String STATUS_CANCELLED = "CANCELLED";
    /** 超时/失败（终态）。 */
    public static final String STATUS_FAILED = "FAILED";

    /** 触发方式。 */
    public static final String TRIGGER_MANUAL = "MANUAL";
    public static final String TRIGGER_DEVICE = "DEVICE";

    @TableId
    private Long id;
    private Long deviceId;
    private Long firmwareId;
    /** MANUAL 后台发起 / DEVICE 0x0B 询问触发。 */
    private String triggerMode;
    /** 见 STATUS_* 常量。 */
    private String status;
    /** 已应答到的最大包号（下一包起点参考；服务器按包号无状态直答，天然续传）。 */
    private Integer currentPack;
    /** PackNum = ceil(file_size / pack_size)。 */
    private Integer totalPack;
    private Integer retryCount;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    /** 失败原因（含 observed-version）。 */
    private String error;
}
