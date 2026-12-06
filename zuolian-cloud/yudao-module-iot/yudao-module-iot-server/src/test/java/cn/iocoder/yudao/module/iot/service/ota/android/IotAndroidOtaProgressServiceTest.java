package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.iot.core.topic.ota.IotDeviceOtaProgressReqDTO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaFirmwareDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.ota.IotOtaTaskRecordDO;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaFirmwareMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.ota.IotOtaTaskRecordMapper;
import cn.iocoder.yudao.module.iot.enums.ota.IotOtaTaskRecordStatusEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link IotAndroidOtaProgressService} 的单元测试类
 *
 * 覆盖：payload 解析、version_report 判定、step->状态机映射、percent 边界收敛、
 * version 缺失按 taskId 兜底、Android 扩展字段透传
 */
public class IotAndroidOtaProgressServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private IotAndroidOtaProgressService progressService;

    @Mock
    private IotOtaTaskRecordMapper otaTaskRecordMapper;
    @Mock
    private IotOtaFirmwareMapper otaFirmwareMapper;

    private IotDeviceDO device;

    @BeforeEach
    public void setUp() {
        device = new IotDeviceDO();
        device.setId(100L);
    }

    // ========== parse ==========

    @Test
    public void testParse_success() {
        String body = "{\"step\":\"downloading\",\"percent\":35,\"version\":\"2.1.0\","
                + "\"currentVersion\":\"2.0.0\",\"result\":\"SUCCESS\",\"errorMsg\":\"boom\",\"taskId\":1024}";
        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload = progressService.parse(body);
        assertNotNull(payload);
        assertEquals("downloading", payload.getStep());
        assertEquals(35, payload.getPercent());
        assertEquals("2.1.0", payload.getVersion());
        assertEquals("2.0.0", payload.getCurrentVersion());
        assertEquals("SUCCESS", payload.getResult());
        assertEquals("boom", payload.getErrorMsg());
        assertEquals(1024L, payload.getTaskId());
    }

    @Test
    public void testParse_invalidJson() {
        assertNull(progressService.parse("{not-json"));
    }

    @Test
    public void testParse_blank() {
        assertNull(progressService.parse("  "));
        assertNull(progressService.parse(null));
    }

    // ========== isVersionReport ==========

    @Test
    public void testIsVersionReport() {
        assertTrue(progressService.isVersionReport(buildPayload("version_report", null, null, null)));
        // 大小写不敏感
        assertTrue(progressService.isVersionReport(buildPayload("VERSION_REPORT", null, null, null)));
        assertFalse(progressService.isVersionReport(buildPayload("downloading", null, null, null)));
        assertFalse(progressService.isVersionReport(null));
    }

    // ========== convert：step -> 状态映射 ==========

    @Test
    public void testConvert_done() {
        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload =
                buildPayload("done", 50, "2.1.0", "SUCCESS");
        payload.setCurrentVersion("2.1.0");
        payload.setTaskId(1024L);
        IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device, payload);
        assertNotNull(reqDTO);
        assertEquals(IotOtaTaskRecordStatusEnum.SUCCESS.getStatus(), reqDTO.getStatus());
        // done 强制 100
        assertEquals(100, reqDTO.getProgress());
        assertEquals("2.1.0", reqDTO.getVersion());
        assertEquals("2.1.0", reqDTO.getCurrentVersion());
        assertEquals("SUCCESS", reqDTO.getResult());
        assertEquals(1024L, reqDTO.getTaskId());
    }

    @Test
    public void testConvert_failed() {
        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload =
                buildPayload("failed", 40, "2.1.0", "FAILED");
        payload.setErrorMsg("download timeout");
        IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device, payload);
        assertNotNull(reqDTO);
        assertEquals(IotOtaTaskRecordStatusEnum.FAILURE.getStatus(), reqDTO.getStatus());
        // 失败保留设备上报百分比
        assertEquals(40, reqDTO.getProgress());
        assertEquals("download timeout", reqDTO.getDescription());
        assertEquals("download timeout", reqDTO.getErrorMsg());
    }

    @Test
    public void testConvert_upgradingSteps() {
        for (String step : List.of("downloading", "verifying", "installing")) {
            IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device,
                    buildPayload(step, 66, "2.1.0", null));
            assertNotNull(reqDTO);
            assertEquals(IotOtaTaskRecordStatusEnum.UPGRADING.getStatus(), reqDTO.getStatus());
            assertEquals(66, reqDTO.getProgress());
            assertEquals(step, reqDTO.getDescription());
        }
    }

    @Test
    public void testConvert_resultFallback() {
        // step 缺失时按 result 兜底
        IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device,
                buildPayload(null, 30, "2.1.0", "SUCCESS"));
        assertEquals(IotOtaTaskRecordStatusEnum.SUCCESS.getStatus(), reqDTO.getStatus());
        // result=SUCCESS 强制 100
        assertEquals(100, reqDTO.getProgress());

        reqDTO = progressService.convert(device, buildPayload(null, 30, "2.1.0", "FAILED"));
        assertEquals(IotOtaTaskRecordStatusEnum.FAILURE.getStatus(), reqDTO.getStatus());
    }

    @Test
    public void testConvert_unknownStep() {
        assertNull(progressService.convert(device, buildPayload("something", 30, "2.1.0", null)));
        assertNull(progressService.convert(device, buildPayload(null, 30, "2.1.0", null)));
        assertNull(progressService.convert(device, null));
    }

    // ========== convert：percent 边界 ==========

    @Test
    public void testConvert_percentBoundary() {
        assertEquals(100, progressService.convert(device,
                buildPayload("downloading", 150, "2.1.0", null)).getProgress());
        assertEquals(0, progressService.convert(device,
                buildPayload("downloading", -10, "2.1.0", null)).getProgress());
        assertEquals(0, progressService.convert(device,
                buildPayload("downloading", null, "2.1.0", null)).getProgress());
    }

    // ========== convert：version 兜底 ==========

    @Test
    public void testConvert_versionFallbackByTaskId() {
        // payload.version 为空，按 taskId 查升级记录 -> 固件版本兜底
        IotOtaTaskRecordDO record = new IotOtaTaskRecordDO();
        record.setTaskId(1024L);
        record.setFirmwareId(9L);
        when(otaTaskRecordMapper.selectListByDeviceIdAndStatus(eq(100L), anySet()))
                .thenReturn(List.of(record));
        IotOtaFirmwareDO firmware = new IotOtaFirmwareDO();
        firmware.setVersion("2.1.0");
        when(otaFirmwareMapper.selectById(9L)).thenReturn(firmware);

        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload =
                buildPayload("downloading", 30, null, null);
        payload.setTaskId(1024L);
        IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device, payload);
        assertEquals("2.1.0", reqDTO.getVersion());
    }

    @Test
    public void testConvert_versionFallback_taskIdMissing() {
        // version 与 taskId 都缺失：不查库，version 为 null
        IotDeviceOtaProgressReqDTO reqDTO = progressService.convert(device,
                buildPayload("downloading", 30, null, null));
        assertNull(reqDTO.getVersion());
        verifyNoInteractions(otaTaskRecordMapper, otaFirmwareMapper);
    }

    private IotAndroidOtaProgressService.AndroidOtaProgressPayload buildPayload(
            String step, Integer percent, String version, String result) {
        IotAndroidOtaProgressService.AndroidOtaProgressPayload payload =
                new IotAndroidOtaProgressService.AndroidOtaProgressPayload();
        payload.setStep(step);
        payload.setPercent(percent);
        payload.setVersion(version);
        payload.setResult(result);
        return payload;
    }

}
