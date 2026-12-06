package cn.iocoder.yudao.module.iot.service.ota;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceRespVO;
import jakarta.validation.Valid;

/**
 * OTA 设备管理 Service 接口
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 后台「OTA 增量更新」设备视角：零新增表，升级状态为 iot_device.firmwareId 与产品最新固件的实时比对结果。
 * 依赖 iot-server 内部的 IotDeviceService、IotOtaFirmwareService、IotOtaTaskRecordService、Android OTA 调度链路。
 *
 * @author 芋道源码
 */
public interface IotOtaDeviceService {

    /**
     * 获得 OTA 设备分页（含当前固件、产品最新固件、升级状态、进行中记录）
     *
     * 筛选升级状态时必须指定产品：升级状态是“设备固件 vs 产品最新固件”的计算值，
     * 无法在 SQL 层跨产品过滤，服务层会全量查询该产品设备后内存过滤 + 手动分页
     *
     * @param pageReqVO 分页查询条件
     * @return OTA 设备分页
     */
    PageResult<IotOtaDeviceRespVO> getOtaDevicePage(@Valid IotOtaDevicePageReqVO pageReqVO);

    /**
     * 登记设备当前固件（管理端初始版本登记，写入 iot_device.firmwareId）
     *
     * 登记后 Android OTA 版本比对即可据此判断设备是否需要增量更新；
     * 设备升级中时禁止登记，避免污染比对口径与进行中记录的 fromFirmwareId
     *
     * @param updateReqVO 登记信息
     */
    void updateOtaDeviceFirmware(@Valid IotOtaDeviceFirmwareUpdateReqVO updateReqVO);

    /**
     * 触发设备 OTA 版本检查
     *
     * 复用 Android OTA 版本上报（version_report）的处理链路：落后则自动创建单设备升级任务并即时推送；
     * 依赖 yudao.iot.ota.enabled = true（否则 MQTT 桥不可用，任务无法下发）
     *
     * @param deviceId 设备编号
     */
    void triggerOtaDeviceCheck(Long deviceId);

}
