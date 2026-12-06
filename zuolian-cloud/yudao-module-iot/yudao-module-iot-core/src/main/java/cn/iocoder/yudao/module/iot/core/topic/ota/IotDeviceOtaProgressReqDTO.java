package cn.iocoder.yudao.module.iot.core.topic.ota;

import cn.iocoder.yudao.module.iot.core.enums.IotDeviceMessageMethodEnum;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 设备 OTA 升级进度上报 Request DTO
 * <p>
 * 用于 {@link IotDeviceMessageMethodEnum#OTA_PROGRESS} 上行消息的 params 参数
 *
 * @author 芋道源码
 * @see <a href="https://help.aliyun.com/zh/iot/user-guide/perform-ota-updates">阿里云 - OTA 升级</a>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotDeviceOtaProgressReqDTO {

    /**
     * 固件版本号
     */
    private String version;

    /**
     * 升级状态
     */
    private Integer status;

    /**
     * 描述信息
     */
    private String description;

    /**
     * 升级进度（0-100）
     */
    private Integer progress;

    // ========== Android OTA 扩展字段（P0）==========

    /**
     * 设备当前实际版本（设备上报，与目标 version 区分；version 指升级的目标版本）
     */
    private String currentVersion;

    /**
     * 升级结果：SUCCESS / FAILED（step 为 done 或 failed 时携带）
     */
    private String result;

    /**
     * 失败原因（result = FAILED 或 step = failed 时携带）
     */
    private String errorMsg;

    /**
     * OTA 任务编号（回传下行指令中的 taskId，便于服务端定位升级记录）
     */
    private Long taskId;

}
