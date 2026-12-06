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
 * 维森远程命令日志 DO（iot_weisensing_command_log，下行审计 + 分级重试计数）。
 *
 * <p>协议应答帧无请求 ID，仅支持单发单答：按 (deviceId, command) 匹配最近一条 SENT（§5.5）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * verification: WeisensingCommandServiceTest
 */
@TableName("iot_weisensing_command_log")
@KeySequence("iot_weisensing_command_log_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeisensingCommandLogDO extends TenantBaseDO {

    // ---------- 状态（§5.5） ----------

    /** 已受理未发出。 */
    public static final String STATUS_PENDING = "PENDING";
    /** 已编码写通道，等设备应答。 */
    public static final String STATUS_SENT = "SENT";
    /** 设备应答匹配成功（含 0x6A 断连旁证，见 error）。 */
    public static final String STATUS_ACKED = "ACKED";
    /** 超时且重试额度用尽。 */
    public static final String STATUS_TIMEOUT = "TIMEOUT";
    /** 受理失败（设备离线等）。 */
    public static final String STATUS_FAILED = "FAILED";

    /** 0x6A 改配后设备先断后答（收不到 0x10）：断连本身视为改配成功的旁证备注（§5.5）。 */
    public static final String ERROR_CONNECTION_CLOSED_AFTER_CONFIG = "connection-closed-after-config";

    @TableId
    private Long id;
    private Long deviceId;
    /** 命令码（如 0x6A=106）。 */
    private Integer command;
    /** 展示名。 */
    private String commandName;
    /** 下行 DATA 十六进制（≤512）。 */
    private String payloadHex;
    /** PENDING/SENT/ACKED/TIMEOUT/FAILED。 */
    private String status;
    /** 失败/旁证备注（≤255）。 */
    private String error;
    /** 应答 DATA 十六进制（≤512）。 */
    private String ackPayloadHex;
    private LocalDateTime ackTime;
    /** 重试已用次数（分级重试 §5.5）。 */
    private Integer retryCount;
}
