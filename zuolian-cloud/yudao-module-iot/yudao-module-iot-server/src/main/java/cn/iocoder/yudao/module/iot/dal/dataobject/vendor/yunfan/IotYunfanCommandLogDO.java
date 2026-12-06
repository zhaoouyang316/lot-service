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
 * 云帆远程命令日志 DO（iot_yunfan_command_log，get/set 下行审计 + 状态机，见 03 §6/§8、05 §4.1）。
 *
 * <p>FDV6-W 报文无 requestId：每设备串行锁保证同一 IMEI 同一时刻仅一条在途命令，
 * 响应靠 imei + opt + 属性键 + 时间窗关联（03 §5）。无 connection_id（云帆不建连接记录）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * state: 命令状态外置本表 + Redis 锁/队列（IOT-12），不依赖单进程内存
 * idempotency: 每设备串行锁；终态释放锁，锁 TTL 兜底
 * verification: YunfanCommandServiceTest（提交/关联/超时/串行锁）
 */
@TableName("iot_yunfan_command_log")
@KeySequence("iot_yunfan_command_log_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IotYunfanCommandLogDO extends TenantBaseDO {

    // ---------- 状态机（03 §6） ----------
    /** 已提交入队，待 owner 发布。 */
    public static final String STATUS_PENDING = "PENDING";
    /** 已发布到 set topic，待响应。 */
    public static final String STATUS_SENT = "SENT";
    /** 响应 res=success。 */
    public static final String STATUS_SUCCESS = "SUCCESS";
    /** 响应 res=fail / 发布失败 / 设备离线。 */
    public static final String STATUS_FAIL = "FAIL";
    /** 超时未收到响应（不自动重试）。 */
    public static final String STATUS_TIMEOUT = "TIMEOUT";

    // ---------- 命令类型（03 §3） ----------
    public static final String TYPE_GET = "get";
    public static final String TYPE_SET = "set";

    @TableId
    private Long id;
    /** 平台设备 iot_device.id。 */
    private Long deviceId;
    /** 设备 IMEI（external_device_id，无 connection 维度）。 */
    private String imei;
    /** get/set。 */
    private String commandType;
    /** 请求属性键（JSON 数组，≤512）。 */
    private String requestKeys;
    /** 下行厂商报文（≤1024）。 */
    private String payload;
    /** PENDING/SENT/SUCCESS/FAIL/TIMEOUT。 */
    private String status;
    /** 响应原文（≤2048）。 */
    private String response;
    /** 失败原因（≤255）。 */
    private String errorMsg;
    private LocalDateTime sentAt;
    private LocalDateTime respondedAt;
    private LocalDateTime timeoutAt;
}