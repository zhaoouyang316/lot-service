package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog.YunfanEventLogPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanEventLogDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan.IotYunfanEventLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云帆动作事件日志单测（yunfan-eventlog-v1）：跳变触发/持续=1 不重记/回落再触发/
 * 首次上报无前值触发/非动作属性忽略/开关关闭不落库/值回落刷新前值/分页透传/异常隔离。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone;
 * verification=本类（全假依赖，无 Spring 上下文；真实独立部署待验收 IOT-17）
 */
class YunfanEventLogServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final Long TENANT_ID = 1L;
    private static final String IMEI = "701D080A07A5";
    private static final long RECEIVED = Instant.parse("2026-11-23T07:30:00Z").toEpochMilli();

    private static final YunfanDeviceRegistry.DeviceIdentity IDENTITY =
            new YunfanDeviceRegistry.DeviceIdentity(DEVICE_ID, TENANT_ID, 31L, IMEI);

    private IotYunfanEventLogMapper eventLogMapper;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private YunfanProperties properties;
    private YunfanEventLogService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        eventLogMapper = Mockito.mock(IotYunfanEventLogMapper.class);
        redis = Mockito.mock(StringRedisTemplate.class);
        valueOps = Mockito.mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        properties = new YunfanProperties();
        service = new YunfanEventLogService();
        ReflectionTestUtils.setField(service, "eventLogMapper", eventLogMapper);
        ReflectionTestUtils.setField(service, "redis", redis);
        ReflectionTestUtils.setField(service, "properties", properties);
    }

    private static String stateKey(String eventKey) {
        return YunfanEventLogService.STATE_PREFIX + DEVICE_ID + ":" + eventKey;
    }

    // ---------- 跳变检测 ----------

    @Test
    void jumpZeroToOneInsertsEvent() {
        when(valueOps.get(stateKey("fallStatus"))).thenReturn("0");

        service.recordIfJumped(IDENTITY, Map.of("fallStatus", 1, "someoneExists", 0), RECEIVED);

        ArgumentCaptor<IotYunfanEventLogDO> captor = ArgumentCaptor.forClass(IotYunfanEventLogDO.class);
        verify(eventLogMapper).insert(captor.capture());
        IotYunfanEventLogDO row = captor.getValue();
        assertEquals(IotYunfanEventLogDO.EVENT_FALL, row.getEventType());
        assertEquals("fallStatus", row.getEventKey());
        assertEquals("1", row.getEventValue());
        assertEquals("0", row.getPrevValue());
        assertEquals(DEVICE_ID, row.getDeviceId());
        assertEquals(IMEI, row.getImei());
        assertEquals(TENANT_ID, row.getTenantId());
        assertTrue(row.getParams().contains("fallStatus"));
        assertTrue(row.getEventId() != null && row.getEventId().length() == 36);
    }

    @Test
    void firstReportWithoutPrevInsertsEvent() {
        when(valueOps.get(stateKey("residentStatus"))).thenReturn(null);

        service.recordIfJumped(IDENTITY, Map.of("residentStatus", 1), RECEIVED);

        ArgumentCaptor<IotYunfanEventLogDO> captor = ArgumentCaptor.forClass(IotYunfanEventLogDO.class);
        verify(eventLogMapper).insert(captor.capture());
        assertEquals(IotYunfanEventLogDO.EVENT_RESIDENT, captor.getValue().getEventType());
        assertNull(captor.getValue().getPrevValue());
    }

    @Test
    void sustainedOneDoesNotReinsert() {
        when(valueOps.get(stateKey("fallStatus"))).thenReturn("1");

        service.recordIfJumped(IDENTITY, Map.of("fallStatus", 1), RECEIVED);

        verify(eventLogMapper, never()).insert(any(IotYunfanEventLogDO.class));
        // 值未变化不重复写前值
        verify(valueOps, never()).set(anyString(), anyString());
    }

    @Test
    void fallBackThenRiseTriggersAgain() {
        // 第一帧：1 →（prev=null）触发并置前值=1
        when(valueOps.get(stateKey("askForHelp"))).thenReturn(null, "1", "0");
        service.recordIfJumped(IDENTITY, Map.of("askForHelp", 1), RECEIVED);
        // 第二帧：0 → 不触发，前值刷为 0
        service.recordIfJumped(IDENTITY, Map.of("askForHelp", 0), RECEIVED);
        // 第三帧：1 → 再触发（prev=0）
        service.recordIfJumped(IDENTITY, Map.of("askForHelp", 1), RECEIVED);

        verify(eventLogMapper, Mockito.times(2)).insert(any(IotYunfanEventLogDO.class));
        ArgumentCaptor<IotYunfanEventLogDO> captor = ArgumentCaptor.forClass(IotYunfanEventLogDO.class);
        verify(eventLogMapper, Mockito.times(2)).insert(captor.capture());
        assertEquals(IotYunfanEventLogDO.EVENT_HELP, captor.getAllValues().get(1).getEventType());
        assertEquals("0", captor.getAllValues().get(1).getPrevValue());
    }

    @Test
    void nonAlarmPropertiesIgnored() {
        when(valueOps.get(anyString())).thenReturn(null);

        service.recordIfJumped(IDENTITY, Map.of("online", 1, "heartBeat", 1, "motionStatus", 2), RECEIVED);

        verify(eventLogMapper, never()).insert(any(IotYunfanEventLogDO.class));
    }

    @Test
    void disabledSwitchSkipsInsertButKeepsNothing() {
        properties.getEventLog().setEnabled(false);

        service.recordIfJumped(IDENTITY, Map.of("fallStatus", 1), RECEIVED);

        verify(eventLogMapper, never()).insert(any(IotYunfanEventLogDO.class));
        verify(valueOps, never()).set(anyString(), anyString());
    }

    @Test
    void redisFailureIsolatedNotPropagated() {
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("redis down"));

        service.recordIfJumped(IDENTITY, Map.of("fallStatus", 1), RECEIVED); // 不抛异常

        verify(eventLogMapper, never()).insert(any(IotYunfanEventLogDO.class));
    }

    // ---------- 分页 ----------

    @Test
    void pageQueryPassthrough() {
        when(eventLogMapper.selectPage(any())).thenReturn(PageResult.empty());

        PageResult<IotYunfanEventLogDO> page = service.getEventLogPage(new YunfanEventLogPageReqVO());

        assertEquals(0, page.getTotal());
        verify(eventLogMapper).selectPage(any(YunfanEventLogPageReqVO.class));
    }
}
