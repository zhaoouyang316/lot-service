package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.core.topic.ota.IotDeviceOtaProgressReqDTO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaTaskRecordMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskRecordStatusEnum;
import jakarta.annotation.Resource;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Android OTA 上行进度转换 Service
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 将 Android 契约的 progress payload（step/percent/result/errorMsg）转换为标准
 * {@link IotDeviceOtaProgressReqDTO}，复用现有 thing.ota.progress 上行链路
 * （IotDeviceMessageSubscriber -> updateOtaRecordProgress 状态机 -> SUCCESS 回写 iot_device.firmwareId）。
 *
 * @author 芋道源码
 */
@Service
@Slf4j
public class IotAndroidOtaProgressService {

    /**
     * 设备启动连上 MQTT 后的版本上报 step，触发服务端版本比对
     */
    public static final String STEP_VERSION_REPORT = "version_report";

    @Resource
    private IotOtaTaskRecordMapper otaTaskRecordMapper;
    @Resource
    private IotOtaFirmwareMapper otaFirmwareMapper;

    /**
     * Android 契约的 progress payload
     */
    @Data
    public static class AndroidOtaProgressPayload {

        /**
         * 升级步骤：version_report | downloading | verifying | installing | done | failed
         */
        private String step;
        /**
         * 进度百分比 0-100
         */
        private Integer percent;
        /**
         * 目标固件版本（回显下行 upgrade 指令中的 version）
         */
        private String version;
        /**
         * 设备当前实际版本
         */
        private String currentVersion;
        /**
         * 结果：SUCCESS / FAILED（step 为 done 或 failed 时携带）
         */
        private String result;
        /**
         * 失败原因
         */
        private String errorMsg;
        /**
         * OTA 任务编号（回显下行指令）
         */
        private Long taskId;

    }

    /**
     * 解析 MQTT payload 字符串
     *
     * @param body MQTT 消息体
     * @return payload，解析失败返回 null
     */
    public AndroidOtaProgressPayload parse(String body) {
        if (StrUtil.isBlank(body)) {
            return null;
        }
        try {
            return JsonUtils.parseObject(body, AndroidOtaProgressPayload.class);
        } catch (Exception e) {
            log.error("[parse][Android OTA progress 消息解析失败 body({})]", StrUtil.maxLength(body, 200), e);
            return null;
        }
    }

    /**
     * 是否为版本上报消息
     */
    public boolean isVersionReport(AndroidOtaProgressPayload payload) {
        return payload != null && STEP_VERSION_REPORT.equalsIgnoreCase(payload.getStep());
    }

    /**
     * 将 Android progress payload 转换为标准 OTA 进度 DTO
     *
     * 转换规则：
     * 1. step=done 或 result=SUCCESS -> 记录状态 SUCCESS（30）
     * 2. step=failed 或 result=FAILED -> 记录状态 FAILURE（40）
     * 3. downloading/verifying/installing -> 记录状态 UPGRADING（20）
     * 4. version 缺失时按 taskId 查升级记录兜底（现有 updateOtaRecordProgress 要求 version 非空）
     *
     * @param device  设备信息
     * @param payload Android progress payload
     * @return 标准 DTO；无法识别的 step 返回 null（调用方忽略）
     */
    public IotDeviceOtaProgressReqDTO convert(IotDeviceDO device, AndroidOtaProgressPayload payload) {
        if (payload == null) {
            return null;
        }
        Integer status = resolveStatus(payload);
        if (status == null) {
            log.warn("[convert][deviceId({}) 无法识别的 OTA step({})，忽略该消息]", device.getId(), payload.getStep());
            return null;
        }
        IotDeviceOtaProgressReqDTO reqDTO = new IotDeviceOtaProgressReqDTO();
        reqDTO.setStatus(status);
        reqDTO.setProgress(resolveProgress(payload));
        reqDTO.setDescription(StrUtil.blankToDefault(payload.getErrorMsg(), payload.getStep()));
        reqDTO.setVersion(resolveVersion(device, payload));
        // Android 扩展字段透传
        reqDTO.setCurrentVersion(payload.getCurrentVersion());
        reqDTO.setResult(payload.getResult());
        reqDTO.setErrorMsg(payload.getErrorMsg());
        reqDTO.setTaskId(payload.getTaskId());
        return reqDTO;
    }

    private Integer resolveStatus(AndroidOtaProgressPayload payload) {
        String step = payload.getStep() == null ? "" : payload.getStep().toLowerCase();
        switch (step) {
            case "done":
                return IotOtaTaskRecordStatusEnum.SUCCESS.getStatus();
            case "failed":
                return IotOtaTaskRecordStatusEnum.FAILURE.getStatus();
            case "downloading":
            case "verifying":
            case "installing":
                return IotOtaTaskRecordStatusEnum.UPGRADING.getStatus();
            default:
                // step 缺失时按 result 兜底
                if ("SUCCESS".equalsIgnoreCase(payload.getResult())) {
                    return IotOtaTaskRecordStatusEnum.SUCCESS.getStatus();
                }
                if ("FAILED".equalsIgnoreCase(payload.getResult())) {
                    return IotOtaTaskRecordStatusEnum.FAILURE.getStatus();
                }
                return null;
        }
    }

    private Integer resolveProgress(AndroidOtaProgressPayload payload) {
        Integer percent = payload.getPercent();
        if (percent == null) {
            percent = 0;
        }
        // 边界收敛到 0-100
        percent = Math.max(0, Math.min(100, percent));
        // 完成时强制 100，失败时保留设备上报的百分比
        String step = payload.getStep() == null ? "" : payload.getStep().toLowerCase();
        if ("done".equals(step) || "SUCCESS".equalsIgnoreCase(payload.getResult())) {
            percent = 100;
        }
        return percent;
    }

    /**
     * 目标版本兜底：payload.version 为空时，按 taskId 查升级记录对应的固件版本
     */
    private String resolveVersion(IotDeviceDO device, AndroidOtaProgressPayload payload) {
        if (StrUtil.isNotBlank(payload.getVersion())) {
            return payload.getVersion();
        }
        Long taskId = payload.getTaskId();
        if (taskId == null) {
            return null;
        }
        List<IotOtaTaskRecordDO> records = otaTaskRecordMapper.selectListByDeviceIdAndStatus(
                device.getId(), IotOtaTaskRecordStatusEnum.IN_PROCESS_STATUSES);
        IotOtaTaskRecordDO record = records == null ? null : records.stream()
                .filter(item -> taskId.equals(item.getTaskId())).findFirst().orElse(null);
        if (record == null) {
            return null;
        }
        IotOtaFirmwareDO firmware = otaFirmwareMapper.selectById(record.getFirmwareId());
        return firmware != null ? firmware.getVersion() : null;
    }

}
