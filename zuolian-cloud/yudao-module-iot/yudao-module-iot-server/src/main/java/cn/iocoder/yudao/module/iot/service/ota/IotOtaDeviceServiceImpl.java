package cn.iocoder.yudao.module.iot.service.ota;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaDeviceUpgradeStateEnum;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskRecordStatusEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotAndroidOtaDispatchService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.*;

/**
 * OTA 设备管理 Service 实现类
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 升级状态为计算值（iot_device.firmwareId vs 产品最新固件 iot_ota_firmware 按 id 降序第一条），
 * 与 {@link IotAndroidOtaDispatchService} 的版本比对口径保持一致，避免两套口径漂移。
 * 幂等：登记固件同值直接返回；trigger-check 重复触发由进行中记录拦截兜底（DispatchService 内部处理）。
 * 失败：upgradeState 筛选未选产品、固件产品不匹配、升级中登记、OTA 桥未启用时抛业务异常。
 * 验证：IotOtaDeviceServiceTest 覆盖状态判定/防呆/手动分页。
 *
 * @author 芋道源码
 */
@Service
@Validated
@Slf4j
public class IotOtaDeviceServiceImpl implements IotOtaDeviceService {

    @Resource
    private IotDeviceService deviceService;
    @Resource
    private IotOtaFirmwareService otaFirmwareService;
    @Resource
    private IotOtaFirmwareMapper otaFirmwareMapper;
    @Resource
    private IotOtaTaskRecordService otaTaskRecordService;
    @Resource
    private IotAndroidOtaDispatchService androidOtaDispatchService;
    @Resource
    private IotOtaProperties otaProperties;

    @Override
    public PageResult<IotOtaDeviceRespVO> getOtaDevicePage(IotOtaDevicePageReqVO pageReqVO) {
        // 1. 获得设备列表
        // 筛选升级状态时必须指定产品：升级状态是“设备 vs 产品最新固件”的计算值，无法在 SQL 层跨产品过滤
        List<IotDeviceDO> devices;
        Long total = 0L;
        if (pageReqVO.getUpgradeState() != null) {
            if (pageReqVO.getProductId() == null) {
                throw exception(OTA_DEVICE_PAGE_REQUIRE_PRODUCT);
            }
            devices = new ArrayList<>(deviceService.getDeviceListByCondition(null, pageReqVO.getProductId()));
            // 内存模糊过滤设备名称、备注名称
            if (StrUtil.isNotBlank(pageReqVO.getDeviceName())) {
                devices.removeIf(device ->
                        !StrUtil.contains(device.getDeviceName(), pageReqVO.getDeviceName()));
            }
            if (StrUtil.isNotBlank(pageReqVO.getNickname())) {
                devices.removeIf(device ->
                        !StrUtil.contains(device.getNickname(), pageReqVO.getNickname()));
            }
        } else {
            PageResult<IotDeviceDO> devicePage = deviceService.getDevicePage(
                    BeanUtils.toBean(pageReqVO, IotDevicePageReqVO.class));
            devices = devicePage.getList();
            total = devicePage.getTotal();
        }

        // 2. 组装固件比对信息 + 升级状态
        List<IotOtaDeviceRespVO> voList = buildOtaDeviceRespVOList(devices);
        // 3. 升级状态筛选（内存过滤） + 手动分页
        if (pageReqVO.getUpgradeState() != null) {
            voList.removeIf(vo -> !pageReqVO.getUpgradeState().equals(vo.getUpgradeState()));
            return buildPageResult(voList, pageReqVO.getPageNo(), pageReqVO.getPageSize());
        }
        // 无升级状态筛选时，DB 层已完成分页，直接返回
        return new PageResult<>(voList, total);
    }

    private List<IotOtaDeviceRespVO> buildOtaDeviceRespVOList(List<IotDeviceDO> devices) {
        if (CollUtil.isEmpty(devices)) {
            return new ArrayList<>();
        }
        // 2.1 按产品查询最新固件（与 Android OTA 版本比对口径一致：id 降序第一条）
        Map<Long, IotOtaFirmwareDO> latestFirmwareMap = new HashMap<>();
        for (Long productId : convertSet(devices, IotDeviceDO::getProductId)) {
            IotOtaFirmwareDO latestFirmware = otaFirmwareMapper.selectLatestByProductId(productId);
            if (latestFirmware != null) {
                latestFirmwareMap.put(productId, latestFirmware);
            }
        }
        // 2.2 查询进行中的升级记录（每设备取最新一条；包装可变列表，排序不依赖底层实现）
        List<IotOtaTaskRecordDO> inProcessRecords = new ArrayList<>(
                otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(
                        convertSet(devices, IotDeviceDO::getId),
                        IotOtaTaskRecordStatusEnum.IN_PROCESS_STATUSES));
        inProcessRecords.sort(Comparator.comparing(IotOtaTaskRecordDO::getId).reversed()); // 新记录在前
        Map<Long, IotOtaTaskRecordDO> inProcessRecordMap = new HashMap<>();
        inProcessRecords.forEach(record -> inProcessRecordMap.putIfAbsent(record.getDeviceId(), record));
        // 2.3 批量查询固件信息（设备当前 + 产品最新 + 记录目标）
        Set<Long> firmwareIds = new HashSet<>();
        devices.forEach(device -> {
            if (device.getFirmwareId() != null) {
                firmwareIds.add(device.getFirmwareId());
            }
        });
        latestFirmwareMap.values().forEach(firmware -> firmwareIds.add(firmware.getId()));
        inProcessRecords.forEach(record -> firmwareIds.add(record.getFirmwareId()));
        Map<Long, IotOtaFirmwareDO> firmwareMap = otaFirmwareService.getOtaFirmwareMap(firmwareIds);
        // 3. 逐设备组装
        List<IotOtaDeviceRespVO> voList = new ArrayList<>();
        for (IotDeviceDO device : devices) {
            voList.add(buildOtaDeviceRespVO(device, latestFirmwareMap.get(device.getProductId()),
                    inProcessRecordMap.get(device.getId()), firmwareMap));
        }
        return voList;
    }

    private IotOtaDeviceRespVO buildOtaDeviceRespVO(IotDeviceDO device, IotOtaFirmwareDO latestFirmware,
                                                    IotOtaTaskRecordDO inProcessRecord,
                                                    Map<Long, IotOtaFirmwareDO> firmwareMap) {
        IotOtaDeviceRespVO vo = new IotOtaDeviceRespVO();
        vo.setId(device.getId());
        vo.setDeviceName(device.getDeviceName());
        vo.setNickname(device.getNickname());
        vo.setState(device.getState());
        vo.setProductId(device.getProductId());
        vo.setCurrentFirmwareId(device.getFirmwareId());
        // 升级状态判定：升级中 > 产品无固件 > 未登记 > 版本比对
        vo.setUpgradeState(calculateUpgradeState(device, latestFirmware, inProcessRecord).getUpgradeState());
        if (latestFirmware != null) {
            vo.setLatestFirmwareId(latestFirmware.getId());
            vo.setLatestFirmwareVersion(latestFirmware.getVersion());
        }
        if (device.getFirmwareId() != null) {
            IotOtaFirmwareDO currentFirmware = firmwareMap.get(device.getFirmwareId());
            vo.setCurrentFirmwareVersion(currentFirmware != null ? currentFirmware.getVersion() : null);
        }
        if (inProcessRecord != null) {
            vo.setRecordId(inProcessRecord.getId());
            vo.setRecordTaskId(inProcessRecord.getTaskId());
            vo.setRecordStatus(inProcessRecord.getStatus());
            vo.setRecordProgress(inProcessRecord.getProgress());
            IotOtaFirmwareDO targetFirmware = firmwareMap.get(inProcessRecord.getFirmwareId());
            vo.setRecordTargetVersion(targetFirmware != null ? targetFirmware.getVersion() : null);
            vo.setRecordUpdateTime(inProcessRecord.getUpdateTime());
        }
        return vo;
    }

    private IotOtaDeviceUpgradeStateEnum calculateUpgradeState(IotDeviceDO device,
                                                               IotOtaFirmwareDO latestFirmware,
                                                               IotOtaTaskRecordDO inProcessRecord) {
        if (inProcessRecord != null) {
            return IotOtaDeviceUpgradeStateEnum.UPGRADING;
        }
        if (latestFirmware == null) {
            return IotOtaDeviceUpgradeStateEnum.NO_FIRMWARE;
        }
        if (device.getFirmwareId() == null) {
            return IotOtaDeviceUpgradeStateEnum.UNREGISTERED;
        }
        return Objects.equals(device.getFirmwareId(), latestFirmware.getId())
                ? IotOtaDeviceUpgradeStateEnum.LATEST : IotOtaDeviceUpgradeStateEnum.PENDING;
    }

    private PageResult<IotOtaDeviceRespVO> buildPageResult(List<IotOtaDeviceRespVO> voList,
                                                           Integer pageNo, Integer pageSize) {
        int total = voList.size();
        int fromIndex = (pageNo - 1) * pageSize;
        if (fromIndex >= total) {
            return new PageResult<>(new ArrayList<>(), (long) total);
        }
        int toIndex = Math.min(fromIndex + pageSize, total);
        return new PageResult<>(new ArrayList<>(voList.subList(fromIndex, toIndex)), (long) total);
    }

    @Override
    public void updateOtaDeviceFirmware(IotOtaDeviceFirmwareUpdateReqVO updateReqVO) {
        // 1. 校验设备、固件存在，且固件属于设备的产品
        IotDeviceDO device = deviceService.validateDeviceExists(updateReqVO.getDeviceId());
        IotOtaFirmwareDO firmware = otaFirmwareService.validateFirmwareExists(updateReqVO.getFirmwareId());
        if (!Objects.equals(firmware.getProductId(), device.getProductId())) {
            throw exception(OTA_DEVICE_FIRMWARE_PRODUCT_NOT_MATCH);
        }
        // 2.1 设备升级中时禁止登记：避免污染版本比对口径与进行中记录的 fromFirmwareId
        List<IotOtaTaskRecordDO> inProcessRecords = otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(
                Set.of(device.getId()), IotOtaTaskRecordStatusEnum.IN_PROCESS_STATUSES);
        if (CollUtil.isNotEmpty(inProcessRecords)) {
            throw exception(OTA_DEVICE_FIRMWARE_IN_PROCESS);
        }
        // 2.2 幂等：登记值与当前值一致时直接返回
        if (Objects.equals(updateReqVO.getFirmwareId(), device.getFirmwareId())) {
            return;
        }
        // 3. 更新设备固件（updateById 定向更新 + 清理设备缓存）
        deviceService.updateDeviceFirmware(updateReqVO.getDeviceId(), updateReqVO.getFirmwareId());
    }

    @Override
    public void triggerOtaDeviceCheck(Long deviceId) {
        // 1. 校验设备存在
        IotDeviceDO device = deviceService.validateDeviceExists(deviceId);
        // 2. 校验 Android OTA 桥已启用（否则自动建的任务无法经 MQTT 桥下发）
        if (!otaProperties.isEnabled()) {
            throw exception(OTA_DEVICE_TRIGGER_CHECK_DISABLED);
        }
        // 3. 查询设备当前固件版本（handleVersionReport 中仅用于日志）
        String currentVersion = null;
        if (device.getFirmwareId() != null) {
            IotOtaFirmwareDO currentFirmware = otaFirmwareService.getOtaFirmware(device.getFirmwareId());
            currentVersion = currentFirmware != null ? currentFirmware.getVersion() : null;
        }
        // 4. 触发版本比对：落后则自动创建单设备升级任务并即时推送（复用 version_report 处理链路）
        androidOtaDispatchService.handleVersionReport(device, currentVersion);
    }

}
