package cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 维森固件登记 DO（iot_weisensing_firmware，§6.2）。
 *
 * <p>固件 bin 由厂商提供，本通道不做内容级校验（格式/签名见 §12-Q15），仅 sha256 完整性留档
 * 供人工比对厂商清单（风险 §13）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无
 * verification: WeisensingOtaSessionServiceTest（升级发起引用校验）/ m1-9 固件管理 API
 */
@TableName("iot_weisensing_firmware")
@KeySequence("iot_weisensing_firmware_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeisensingFirmwareDO extends TenantBaseDO {

    /** 可被新升级任务引用。 */
    public static final String STATUS_ENABLED = "ENABLED";
    /** 停用：不再被新升级任务引用（存量会话不受影响）。 */
    public static final String STATUS_DISABLED = "DISABLED";

    @TableId
    private Long id;
    /** 协议版本值 val=(day<<11)|(month<<6)|(year-2000)，VERIFIED 比对用（§6.6）。 */
    private Integer versionRaw;
    /** 展示串（解析自 version_raw，如 2026.11.03）。 */
    private String versionText;
    /** firmware-dir 下相对路径。 */
    private String filePath;
    private Integer fileSize;
    /** 完整性留档（人工比对厂商清单）。 */
    private String sha256;
    /** 每包 DATA 字节数（厂商实测 2019；升级会话开始后不可变，§6.1）。 */
    private Integer packSize;
    /** PackNum = ceil(file_size / pack_size)。 */
    private Integer packNum;
    /** 见 STATUS_* 常量。 */
    private String status;
    private String remark;
}
