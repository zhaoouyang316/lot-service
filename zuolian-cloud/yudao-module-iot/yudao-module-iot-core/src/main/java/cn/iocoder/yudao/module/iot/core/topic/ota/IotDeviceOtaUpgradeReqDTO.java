package cn.iocoder.yudao.module.iot.core.topic.ota;

import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 设备 OTA 固件升级推送 Request DTO
 * <p>
 * 用于 {@link IotDeviceMessageMethodEnum#OTA_UPGRADE} 下行消息的 params 参数
 *
 * @author 芋道源码
 * @see <a href="https://help.aliyun.com/zh/iot/user-guide/perform-ota-updates">阿里云 - OTA 升级</a>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotDeviceOtaUpgradeReqDTO {

    /**
     * 固件版本号
     */
    private String version;

    /**
     * 固件文件下载地址
     */
    private String fileUrl;

    /**
     * 固件文件大小（字节）
     */
    private Long fileSize;

    /**
     * 固件文件摘要算法
     */
    private String fileDigestAlgorithm;

    /**
     * 固件文件摘要值
     */
    private String fileDigestValue;

    // ========== Android OTA 扩展字段（P0）==========

    /**
     * OTA 任务编号
     *
     * Android 端回传 progress 时携带，用于服务端定位升级记录
     */
    private Long taskId;

    /**
     * 更新策略：0 = 可选升级（默认，设备提醒后由用户确认）、1 = 强制升级
     */
    private Integer strategy;

    /**
     * 包类型：FULL = 全量包、PATCH = 差分包（P1 差分上线前恒为 FULL）
     */
    private String packageType;

    /**
     * 差分包基线版本（仅 PATCH 时有效，指明该差分包适用的设备当前版本）
     */
    private String baseVersion;

    /**
     * 差分包文件下载地址（仅 PATCH 时有效）
     */
    private String patchUrl;

    /**
     * 差分包文件大小（字节，仅 PATCH 时有效）
     */
    private Long patchSize;

    /**
     * 差分包文件摘要值（仅 PATCH 时有效）
     */
    private String patchDigest;

    /**
     * 一次性下载令牌，用于 /v2-pass/iot/ota/download 免登录下载
     */
    private String downloadToken;

    /**
     * 设备当前版本（下发时服务端记录的设备版本，供设备端比对参考）
     */
    private String currentVersion;

}
