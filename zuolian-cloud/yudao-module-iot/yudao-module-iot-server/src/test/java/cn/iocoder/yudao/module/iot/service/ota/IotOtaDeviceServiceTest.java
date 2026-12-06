package cn.iocoder.yudao.module.iot.service.ota;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceFirmwareUpdateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.device.IotOtaDeviceRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaDeviceUpgradeStateEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotAndroidOtaDispatchService;
import cn.iocoder.yudao.module.iot.service.ota.android.IotOtaProperties;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DEVICE_FIRMWARE_IN_PROCESS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DEVICE_FIRMWARE_PRODUCT_NOT_MATCH;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DEVICE_PAGE_REQUIRE_PRODUCT;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DEVICE_TRIGGER_CHECK_DISABLED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link IotOtaDeviceServiceImpl} 的单元测试类
 *
 * 覆盖：升级状态判定（待升级/已最新/未登记/升级中/产品无固件）、升级状态筛选的手动分页、
 * 登记固件防呆（产品不匹配/升级中拦截/同值幂等）、触发检查（OTA 桥未启用/正常触发）
 */
public class IotOtaDeviceServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private IotOtaDeviceServiceImpl otaDeviceService;

    @Mock
    private IotDeviceService deviceService;
    @Mock
    private IotOtaFirmwareService otaFirmwareService;
    @Mock
    private IotOtaFirmwareMapper otaFirmwareMapper;
    @Mock
    private IotOtaTaskRecordService otaTaskRecordService;
    @Mock
    private IotAndroidOtaDispatchService androidOtaDispatchService;
    @Mock
    private IotOtaProperties otaProperties;

    // ========== getOtaDevicePage ==========

    @Test
    public void testGetOtaDevicePage_upgradeStateWithoutProduct() {
        // 筛选升级状态但未选产品：升级状态依赖产品最新固件，必须报错
        IotOtaDevicePageReqVO pageReqVO = new IotOtaDevicePageReqVO();
        pageReqVO.setUpgradeState(IotOtaDeviceUpgradeStateEnum.PENDING.getUpgradeState());
        assertServiceException(() -> otaDeviceService.getOtaDevicePage(pageReqVO),
                OTA_DEVICE_PAGE_REQUIRE_PRODUCT);
    }

    @Test
    public void testGetOtaDevicePage_assembleStates() {
        // 准备：产品 5 最新固件 id=9 v2.1.0；产品 6 无固件
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(buildFirmware(9L, 5L, "2.1.0"));
        when(otaFirmwareMapper.selectLatestByProductId(6L)).thenReturn(null);
        // 设备 100 待升级、101 已最新、102 未登记、103 升级中、104 产品无固件
        List<IotDeviceDO> devices = List.of(
                buildDevice(100L, 5L, 1L), buildDevice(101L, 5L, 9L), buildDevice(102L, 5L, null),
                buildDevice(103L, 5L, 1L), buildDevice(104L, 6L, null));
        when(deviceService.getDevicePage(any(IotDevicePageReqVO.class)))
                .thenReturn(new PageResult<>(devices, 5L));
        // 设备 103 有一条进行中的记录（任务 888，目标固件 9，进度 60）
        IotOtaTaskRecordDO inProcess = buildRecord(555L, 103L, 9L);
        when(otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(anySet(), anySet()))
                .thenReturn(List.of(inProcess));
        // 固件 1=v2.0.0、9=v2.1.0
        when(otaFirmwareService.getOtaFirmwareMap(anyCollection()))
                .thenReturn(Map.of(1L, buildFirmware(1L, 5L, "2.0.0"), 9L, buildFirmware(9L, 5L, "2.1.0")));

        // 调用（无升级状态筛选，走 DB 分页）
        PageResult<IotOtaDeviceRespVO> pageResult = otaDeviceService.getOtaDevicePage(new IotOtaDevicePageReqVO());

        // 断言：总数 + 各设备升级状态 + 组装字段
        assertEquals(5L, pageResult.getTotal());
        Map<Long, IotOtaDeviceRespVO> voMap = new HashMap<>();
        pageResult.getList().forEach(vo -> voMap.put(vo.getId(), vo));
        IotOtaDeviceRespVO vo100 = voMap.get(100L);
        assertEquals(IotOtaDeviceUpgradeStateEnum.PENDING.getUpgradeState(), vo100.getUpgradeState());
        assertEquals("2.0.0", vo100.getCurrentFirmwareVersion());
        assertEquals("2.1.0", vo100.getLatestFirmwareVersion());
        assertEquals(IotOtaDeviceUpgradeStateEnum.LATEST.getUpgradeState(), voMap.get(101L).getUpgradeState());
        assertEquals(IotOtaDeviceUpgradeStateEnum.UNREGISTERED.getUpgradeState(), voMap.get(102L).getUpgradeState());
        IotOtaDeviceRespVO vo103 = voMap.get(103L);
        assertEquals(IotOtaDeviceUpgradeStateEnum.UPGRADING.getUpgradeState(), vo103.getUpgradeState());
        assertEquals(888L, vo103.getRecordTaskId());
        assertEquals(60, vo103.getRecordProgress());
        assertEquals("2.1.0", vo103.getRecordTargetVersion());
        IotOtaDeviceRespVO vo104 = voMap.get(104L);
        assertEquals(IotOtaDeviceUpgradeStateEnum.NO_FIRMWARE.getUpgradeState(), vo104.getUpgradeState());
        assertEquals(null, vo104.getLatestFirmwareId());
    }

    @Test
    public void testGetOtaDevicePage_filterAndManualPage() {
        // 准备：产品 5 最新固件 id=9；设备 100 待升级、101 已最新、102 待升级
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(buildFirmware(9L, 5L, "2.1.0"));
        when(deviceService.getDeviceListByCondition(isNull(), eq(5L))).thenReturn(List.of(
                buildDevice(100L, 5L, 1L), buildDevice(101L, 5L, 9L), buildDevice(102L, 5L, 2L)));
        when(otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(anySet(), anySet()))
                .thenReturn(List.of());
        when(otaFirmwareService.getOtaFirmwareMap(anyCollection()))
                .thenReturn(Map.of(1L, buildFirmware(1L, 5L, "2.0.0"), 2L, buildFirmware(2L, 5L, "2.0.5"),
                        9L, buildFirmware(9L, 5L, "2.1.0")));

        // 调用：筛选“待升级”，pageSize=1（内存过滤后手动分页）
        IotOtaDevicePageReqVO pageReqVO = new IotOtaDevicePageReqVO();
        pageReqVO.setProductId(5L);
        pageReqVO.setUpgradeState(IotOtaDeviceUpgradeStateEnum.PENDING.getUpgradeState());
        pageReqVO.setPageSize(1);
        PageResult<IotOtaDeviceRespVO> pageResult = otaDeviceService.getOtaDevicePage(pageReqVO);

        // 断言：过滤后共 2 条待升级，第 1 页只有设备 100
        assertEquals(2L, pageResult.getTotal());
        assertEquals(1, pageResult.getList().size());
        assertEquals(100L, pageResult.getList().get(0).getId());
    }

    // ========== updateOtaDeviceFirmware ==========

    @Test
    public void testUpdateOtaDeviceFirmware_success() {
        when(deviceService.validateDeviceExists(100L)).thenReturn(buildDevice(100L, 5L, 1L));
        when(otaFirmwareService.validateFirmwareExists(9L)).thenReturn(buildFirmware(9L, 5L, "2.1.0"));
        when(otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(anySet(), anySet()))
                .thenReturn(List.of());

        IotOtaDeviceFirmwareUpdateReqVO reqVO = new IotOtaDeviceFirmwareUpdateReqVO();
        reqVO.setDeviceId(100L);
        reqVO.setFirmwareId(9L);
        otaDeviceService.updateOtaDeviceFirmware(reqVO);

        // 断言：更新设备固件（内部 updateById + 清缓存）
        verify(deviceService).updateDeviceFirmware(100L, 9L);
    }

    @Test
    public void testUpdateOtaDeviceFirmware_productNotMatch() {
        when(deviceService.validateDeviceExists(100L)).thenReturn(buildDevice(100L, 5L, 1L));
        when(otaFirmwareService.validateFirmwareExists(9L)).thenReturn(buildFirmware(9L, 6L, "2.1.0"));

        IotOtaDeviceFirmwareUpdateReqVO reqVO = new IotOtaDeviceFirmwareUpdateReqVO();
        reqVO.setDeviceId(100L);
        reqVO.setFirmwareId(9L);
        assertServiceException(() -> otaDeviceService.updateOtaDeviceFirmware(reqVO),
                OTA_DEVICE_FIRMWARE_PRODUCT_NOT_MATCH);
        verify(deviceService, never()).updateDeviceFirmware(anyLong(), anyLong());
    }

    @Test
    public void testUpdateOtaDeviceFirmware_inProcess() {
        when(deviceService.validateDeviceExists(100L)).thenReturn(buildDevice(100L, 5L, 1L));
        when(otaFirmwareService.validateFirmwareExists(9L)).thenReturn(buildFirmware(9L, 5L, "2.1.0"));
        when(otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(anySet(), anySet()))
                .thenReturn(List.of(buildRecord(555L, 100L, 9L)));

        IotOtaDeviceFirmwareUpdateReqVO reqVO = new IotOtaDeviceFirmwareUpdateReqVO();
        reqVO.setDeviceId(100L);
        reqVO.setFirmwareId(9L);
        assertServiceException(() -> otaDeviceService.updateOtaDeviceFirmware(reqVO),
                OTA_DEVICE_FIRMWARE_IN_PROCESS);
        verify(deviceService, never()).updateDeviceFirmware(anyLong(), anyLong());
    }

    @Test
    public void testUpdateOtaDeviceFirmware_idempotent() {
        // 登记值与当前值一致：幂等直接返回，不触发更新
        when(deviceService.validateDeviceExists(100L)).thenReturn(buildDevice(100L, 5L, 9L));
        when(otaFirmwareService.validateFirmwareExists(9L)).thenReturn(buildFirmware(9L, 5L, "2.1.0"));
        when(otaTaskRecordService.getOtaTaskRecordListByDeviceIdAndStatus(anySet(), anySet()))
                .thenReturn(List.of());

        IotOtaDeviceFirmwareUpdateReqVO reqVO = new IotOtaDeviceFirmwareUpdateReqVO();
        reqVO.setDeviceId(100L);
        reqVO.setFirmwareId(9L);
        otaDeviceService.updateOtaDeviceFirmware(reqVO);

        verify(deviceService, never()).updateDeviceFirmware(anyLong(), anyLong());
    }

    // ========== triggerOtaDeviceCheck ==========

    @Test
    public void testTriggerOtaDeviceCheck_success() {
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        when(deviceService.validateDeviceExists(100L)).thenReturn(device);
        when(otaProperties.isEnabled()).thenReturn(true);
        when(otaFirmwareService.getOtaFirmware(1L)).thenReturn(buildFirmware(1L, 5L, "2.0.0"));

        otaDeviceService.triggerOtaDeviceCheck(100L);

        // 断言：复用 version_report 处理链路，携带当前固件版本（用于日志）
        verify(androidOtaDispatchService).handleVersionReport(device, "2.0.0");
    }

    @Test
    public void testTriggerOtaDeviceCheck_disabled() {
        when(deviceService.validateDeviceExists(100L)).thenReturn(buildDevice(100L, 5L, 1L));
        when(otaProperties.isEnabled()).thenReturn(false);

        assertServiceException(() -> otaDeviceService.triggerOtaDeviceCheck(100L),
                OTA_DEVICE_TRIGGER_CHECK_DISABLED);
        verifyNoInteractions(androidOtaDispatchService);
    }

    @Test
    public void testTriggerOtaDeviceCheck_withoutFirmware() {
        // 设备未登记固件：currentVersion 为 null，仍可触发比对
        IotDeviceDO device = buildDevice(100L, 5L, null);
        when(deviceService.validateDeviceExists(100L)).thenReturn(device);
        when(otaProperties.isEnabled()).thenReturn(true);

        otaDeviceService.triggerOtaDeviceCheck(100L);

        verify(androidOtaDispatchService).handleVersionReport(device, null);
    }

    private IotDeviceDO buildDevice(Long id, Long productId, Long firmwareId) {
        IotDeviceDO device = new IotDeviceDO();
        device.setId(id);
        device.setDeviceName("dev" + id);
        device.setProductId(productId);
        device.setFirmwareId(firmwareId);
        return device;
    }

    private IotOtaFirmwareDO buildFirmware(Long id, Long productId, String version) {
        IotOtaFirmwareDO firmware = new IotOtaFirmwareDO();
        firmware.setId(id);
        firmware.setProductId(productId);
        firmware.setVersion(version);
        return firmware;
    }

    private IotOtaTaskRecordDO buildRecord(Long id, Long deviceId, Long firmwareId) {
        IotOtaTaskRecordDO record = new IotOtaTaskRecordDO();
        record.setId(id);
        record.setTaskId(888L);
        record.setDeviceId(deviceId);
        record.setFirmwareId(firmwareId);
        record.setProgress(60);
        record.setStatus(20);
        record.setUpdateTime(LocalDateTime.of(2026, 11, 1, 10, 0));
        return record;
    }

}
