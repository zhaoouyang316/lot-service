package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.iot.controller.admin.ota.vo.task.IotOtaTaskCreateReqVO;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaTaskRecordMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskDeviceScopeEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaFirmwareService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaTaskRecordService;
import cn.iocoder.yudao.module.iot.service.ota.IotOtaTaskService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link IotAndroidOtaDispatchService} 的单元测试类
 *
 * 覆盖：版本比对自动建任务（参数校验）、已是最新/无固件/升级中跳过、
 * 即时推送的在线推送与离线/设备缺失/固件缺失跳过
 */
public class IotAndroidOtaDispatchServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private IotAndroidOtaDispatchService dispatchService;

    @Mock
    private IotOtaTaskService otaTaskService;
    @Mock
    private IotOtaTaskRecordService otaTaskRecordService;
    @Mock
    private IotOtaFirmwareService otaFirmwareService;
    @Mock
    private IotOtaFirmwareMapper otaFirmwareMapper;
    @Mock
    private IotOtaTaskRecordMapper otaTaskRecordMapper;
    @Mock
    private IotDeviceService deviceService;

    // ========== handleVersionReport ==========

    @Test
    public void testHandleVersionReport_createAutoTask() {
        // 准备：设备当前固件 id=1，产品最新固件 id=9（落后），无进行中记录
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        IotOtaFirmwareDO latest = buildFirmware(9L, "2.1.0");
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(latest);
        when(otaTaskRecordMapper.selectListByDeviceIdAndStatus(eq(100L), anySet())).thenReturn(List.of());
        when(otaTaskService.createOtaTask(org.mockito.ArgumentMatchers.any())).thenReturn(888L);

        // 调用
        dispatchService.handleVersionReport(device, "2.0.0");

        // 断言：自动创建单设备任务，参数完整
        ArgumentCaptor<IotOtaTaskCreateReqVO> captor = ArgumentCaptor.forClass(IotOtaTaskCreateReqVO.class);
        verify(otaTaskService).createOtaTask(captor.capture());
        IotOtaTaskCreateReqVO reqVO = captor.getValue();
        assertTrue(reqVO.getName().startsWith("auto-dev001-"));
        assertEquals(9L, reqVO.getFirmwareId());
        assertEquals(IotOtaTaskDeviceScopeEnum.SELECT.getScope(), reqVO.getDeviceScope());
        assertEquals(List.of(100L), reqVO.getDeviceIds());
        assertEquals(0, reqVO.getStrategy());
    }

    @Test
    public void testHandleVersionReport_alreadyLatest_skip() {
        // 设备固件 id 与最新固件 id 相同
        IotDeviceDO device = buildDevice(100L, 5L, 9L);
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(buildFirmware(9L, "2.1.0"));
        dispatchService.handleVersionReport(device, "2.1.0");
        verifyNoInteractions(otaTaskService, otaTaskRecordMapper);
    }

    @Test
    public void testHandleVersionReport_noFirmware_skip() {
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(null);
        dispatchService.handleVersionReport(device, "2.0.0");
        verifyNoInteractions(otaTaskService);
    }

    @Test
    public void testHandleVersionReport_inProcess_skip() {
        // 已有进行中的升级记录，不重复建任务
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        when(otaFirmwareMapper.selectLatestByProductId(5L)).thenReturn(buildFirmware(9L, "2.1.0"));
        IotOtaTaskRecordDO inProcess = new IotOtaTaskRecordDO();
        inProcess.setTaskId(777L);
        when(otaTaskRecordMapper.selectListByDeviceIdAndStatus(eq(100L), anySet()))
                .thenReturn(List.of(inProcess));
        dispatchService.handleVersionReport(device, "2.0.0");
        verifyNoInteractions(otaTaskService);
    }

    // ========== pushPendingRecords ==========

    @Test
    public void testPushPendingRecords_pushOnlineDevice() {
        IotOtaTaskDO task = new IotOtaTaskDO();
        task.setId(888L);
        when(otaTaskService.getOtaTask(888L)).thenReturn(task);
        IotOtaTaskRecordDO record = buildRecord(666L, 100L, 9L);
        when(otaTaskRecordMapper.selectListByTaskIdAndStatus(eq(888L), anySet()))
                .thenReturn(List.of(record));
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        device.setState(IotDeviceStateEnum.ONLINE.getState());
        when(deviceService.getDeviceFromCache(100L)).thenReturn(device);
        IotOtaFirmwareDO firmware = buildFirmware(9L, "2.1.0");
        when(otaFirmwareService.getOtaFirmware(9L)).thenReturn(firmware);

        // 调用
        dispatchService.pushPendingRecords(888L);

        // 断言：复用现有推送链路
        verify(otaTaskRecordService).pushOtaTaskRecord(record, firmware, device);
    }

    @Test
    public void testPushPendingRecords_taskMissing_skip() {
        when(otaTaskService.getOtaTask(888L)).thenReturn(null);
        dispatchService.pushPendingRecords(888L);
        verifyNoInteractions(otaTaskRecordMapper, otaTaskRecordService);
    }

    @Test
    public void testPushPendingRecords_offlineDevice_skip() {
        IotOtaTaskDO task = new IotOtaTaskDO();
        task.setId(888L);
        when(otaTaskService.getOtaTask(888L)).thenReturn(task);
        when(otaTaskRecordMapper.selectListByTaskIdAndStatus(eq(888L), anySet()))
                .thenReturn(List.of(buildRecord(666L, 100L, 9L)));
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        device.setState(IotDeviceStateEnum.OFFLINE.getState());
        when(deviceService.getDeviceFromCache(100L)).thenReturn(device);

        dispatchService.pushPendingRecords(888L);

        // 离线设备保持 PENDING，由现有 IotOtaUpgradeJob 定时兜底
        verifyNoInteractions(otaTaskRecordService);
    }

    @Test
    public void testPushPendingRecords_deviceMissing_skip() {
        IotOtaTaskDO task = new IotOtaTaskDO();
        task.setId(888L);
        when(otaTaskService.getOtaTask(888L)).thenReturn(task);
        when(otaTaskRecordMapper.selectListByTaskIdAndStatus(eq(888L), anySet()))
                .thenReturn(List.of(buildRecord(666L, 100L, 9L)));
        when(deviceService.getDeviceFromCache(100L)).thenReturn(null);

        dispatchService.pushPendingRecords(888L);

        verifyNoInteractions(otaTaskRecordService);
    }

    @Test
    public void testPushPendingRecords_firmwareMissing_skip() {
        IotOtaTaskDO task = new IotOtaTaskDO();
        task.setId(888L);
        when(otaTaskService.getOtaTask(888L)).thenReturn(task);
        when(otaTaskRecordMapper.selectListByTaskIdAndStatus(eq(888L), anySet()))
                .thenReturn(List.of(buildRecord(666L, 100L, 9L)));
        IotDeviceDO device = buildDevice(100L, 5L, 1L);
        device.setState(IotDeviceStateEnum.ONLINE.getState());
        when(deviceService.getDeviceFromCache(100L)).thenReturn(device);
        when(otaFirmwareService.getOtaFirmware(9L)).thenReturn(null);

        dispatchService.pushPendingRecords(888L);

        verify(otaTaskRecordService, never()).pushOtaTaskRecord(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    private IotDeviceDO buildDevice(Long id, Long productId, Long firmwareId) {
        IotDeviceDO device = new IotDeviceDO();
        device.setId(id);
        device.setDeviceName("dev001");
        device.setProductId(productId);
        device.setFirmwareId(firmwareId);
        return device;
    }

    private IotOtaFirmwareDO buildFirmware(Long id, String version) {
        IotOtaFirmwareDO firmware = new IotOtaFirmwareDO();
        firmware.setId(id);
        firmware.setVersion(version);
        return firmware;
    }

    private IotOtaTaskRecordDO buildRecord(Long id, Long deviceId, Long firmwareId) {
        IotOtaTaskRecordDO record = new IotOtaTaskRecordDO();
        record.setId(id);
        record.setTaskId(888L);
        record.setDeviceId(deviceId);
        record.setFirmwareId(firmwareId);
        return record;
    }

}
