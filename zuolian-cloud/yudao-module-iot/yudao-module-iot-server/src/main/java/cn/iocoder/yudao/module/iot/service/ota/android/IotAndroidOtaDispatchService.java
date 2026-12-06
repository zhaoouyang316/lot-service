package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.task.IotOtaTaskCreateReqVO;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaTaskRecordMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskDeviceScopeEnum;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskRecordStatusEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaFirmwareService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaTaskRecordService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaTaskService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Android OTA 下发调度 Service
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 职责：版本比对（device.firmwareId vs 产品最新固件）、自动创建单设备升级任务、
 * 复用 pushOtaTaskRecord 走消息总线按 serverId 路由到 {@link IotAndroidOtaMqttComponent} 下发；
 * 任务创建后即时推送（离线设备由现有 IotOtaUpgradeJob 定时兜底，不改动它）。
 *
 * 版本比对口径（P0 简化）：信任 iot_device.firmwareId（升级 SUCCESS 回写 + 管理端初始登记），
 * 设备上报的 currentVersion 仅记录日志，不参与比对；降级场景由管理端建任务的版本约束兜底。
 *
 * @author 芋道源码
 */
@Service
@Slf4j
public class IotAndroidOtaDispatchService {

    /**
     * 自动任务名前缀；后接 deviceName + 时间戳，保证 createOtaTask 名称唯一校验通过
     */
    private static final String AUTO_TASK_NAME_PREFIX = "auto-";

    @Resource
    private IotOtaTaskService otaTaskService;
    @Resource
    private IotOtaTaskRecordService otaTaskRecordService;
    @Resource
    private IotOtaFirmwareService otaFirmwareService;
    @Resource
    private IotOtaFirmwareMapper otaFirmwareMapper;
    @Resource
    private IotOtaTaskRecordMapper otaTaskRecordMapper;
    @Resource
    private IotDeviceService deviceService;

    /**
     * 处理设备版本上报：比对产品最新固件，有更新则自动创建升级任务并即时推送
     *
     * 触发时机：设备启动连上 MQTT 后上报 version_report、CheckScheduler 定时扫描
     *
     * @param device         设备信息
     * @param currentVersion 设备上报的当前版本（仅日志，不参与比对）
     */
    public void handleVersionReport(IotDeviceDO device, String currentVersion) {
        // 1. 查询产品最新固件
        IotOtaFirmwareDO latestFirmware = otaFirmwareMapper.selectLatestByProductId(device.getProductId());
        if (latestFirmware == null || Objects.equals(device.getFirmwareId(), latestFirmware.getId())) {
            log.info("[handleVersionReport][deviceId({}) deviceName({}) 当前版本({}) 已是最新({})，无需升级]",
                    device.getId(), device.getDeviceName(), currentVersion,
                    latestFirmware != null ? latestFirmware.getVersion() : "无固件");
            return;
        }
        // 2. 设备已在升级中则跳过，避免重复建任务
        List<IotOtaTaskRecordDO> inProcessRecords = otaTaskRecordMapper.selectListByDeviceIdAndStatus(
                device.getId(), IotOtaTaskRecordStatusEnum.IN_PROCESS_STATUSES);
        if (!inProcessRecords.isEmpty()) {
            log.info("[handleVersionReport][deviceId({}) 已有进行中的升级记录({})，跳过自动建任务]",
                    device.getId(), inProcessRecords.get(0).getTaskId());
            return;
        }
        // 3. 自动创建单设备升级任务（strategy = 0 可选升级，由设备端提醒用户确认）
        IotOtaTaskCreateReqVO createReqVO = new IotOtaTaskCreateReqVO();
        createReqVO.setName(AUTO_TASK_NAME_PREFIX + device.getDeviceName() + "-" + System.currentTimeMillis());
        createReqVO.setDescription("Android OTA 版本上报触发的自动升级");
        createReqVO.setFirmwareId(latestFirmware.getId());
        createReqVO.setDeviceScope(IotOtaTaskDeviceScopeEnum.SELECT.getScope());
        createReqVO.setDeviceIds(List.of(device.getId()));
        createReqVO.setStrategy(0);
        Long taskId = otaTaskService.createOtaTask(createReqVO);
        log.info("[handleVersionReport][deviceId({}) deviceName({}) 上报版本({}) 落后于最新({})，已创建自动任务({})]",
                device.getId(), device.getDeviceName(), currentVersion, latestFirmware.getVersion(), taskId);
        // 4. 即时推送（createOtaTask 内部已对在线设备即时推送，这里无需重复调用；
        //    若设备此刻恰好离线，记录保持 PENDING，由 IotOtaUpgradeJob 定时兜底）
    }

    /**
     * 推送任务下的 PENDING 升级记录（仅在线设备）
     *
     * 使用场景：任务创建后即时推送（K5 决策：MQTT 即时推送）。复用 pushOtaTaskRecord 全链路：
     * 组装 thing.ota.upgrade 消息 -> sendDeviceMessage -> 按 serverId 路由到网关协议（含 Android OTA 桥）
     *
     * @param taskId 任务编号
     */
    public void pushPendingRecords(Long taskId) {
        IotOtaTaskDO task = otaTaskService.getOtaTask(taskId);
        if (task == null) {
            log.warn("[pushPendingRecords][任务({}) 不存在，忽略推送]", taskId);
            return;
        }
        List<IotOtaTaskRecordDO> records = otaTaskRecordMapper.selectListByTaskIdAndStatus(
                taskId, Set.of(IotOtaTaskRecordStatusEnum.PENDING.getStatus()));
        for (IotOtaTaskRecordDO record : records) {
            try {
                pushTaskRecord(record);
            } catch (Exception e) {
                // 单条失败不影响其他设备；pushTaskRecord 内部已记录失败原因，这里兜底记堆栈
                log.error("[pushPendingRecords][推送升级记录({}) 失败]", record.getId(), e);
            }
        }
    }

    /**
     * 推送单条升级记录：设备不在线则跳过（保持 PENDING）
     */
    private void pushTaskRecord(IotOtaTaskRecordDO record) {
        IotDeviceDO device = deviceService.getDeviceFromCache(record.getDeviceId());
        if (device == null) {
            log.warn("[pushTaskRecord][升级记录({}) 对应设备({}) 不存在，跳过推送]", record.getId(), record.getDeviceId());
            return;
        }
        if (IotDeviceStateEnum.isNotOnline(device.getState())) {
            log.info("[pushTaskRecord][设备({}) 不在线，保持 PENDING 由定时任务兜底]", device.getId());
            return;
        }
        IotOtaFirmwareDO firmware = otaFirmwareService.getOtaFirmware(record.getFirmwareId());
        if (firmware == null) {
            log.warn("[pushTaskRecord][升级记录({}) 对应固件({}) 不存在，跳过推送]", record.getId(), record.getFirmwareId());
            return;
        }
        otaTaskRecordService.pushOtaTaskRecord(record, firmware, device);
    }

}
