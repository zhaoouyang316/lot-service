package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.command.YunfanCommandPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanCommandLogDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan.IotYunfanCommandLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 云帆下行命令编排单测（03 §5/§6/§7）：提交门禁/产品校验/离线门禁/模板值域校验/串行锁/入队/
 * drain 发布/响应关联/超时 sweep/PENDING 恢复（全假依赖，镜像 WeisensingCommandServiceTest）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖 + 真实模板值域）
 */
class YunfanCommandServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final Long PRODUCT_ID = 88L;
    private static final String IMEI = "860123456789012";
    private static final String LOCK_KEY = YunfanCommandService.LOCK_PREFIX + IMEI;

    private IotYunfanCommandLogMapper commandLogMapper;
    private IotDeviceMapper deviceMapper;
    private IotProductMapper productMapper;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private ListOperations<String, String> listOps;
    private YunfanCommandService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        commandLogMapper = Mockito.mock(IotYunfanCommandLogMapper.class);
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        productMapper = Mockito.mock(IotProductMapper.class);
        redis = Mockito.mock(StringRedisTemplate.class);
        valueOps = Mockito.mock(ValueOperations.class);
        listOps = Mockito.mock(ListOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.opsForList()).thenReturn(listOps);
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any())).thenReturn(1L);

        service = new YunfanCommandService();
        YunfanProperties properties = new YunfanProperties();
        ReflectionTestUtils.setField(service, "commandLogMapper", commandLogMapper);
        ReflectionTestUtils.setField(service, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(service, "productMapper", productMapper);
        ReflectionTestUtils.setField(service, "redis", redis);
        ReflectionTestUtils.setField(service, "properties", properties);

        IotDeviceDO device = IotDeviceDO.builder().id(DEVICE_ID).productId(PRODUCT_ID)
                .externalDeviceId(IMEI).deviceType(0).state(1).build();
        device.setTenantId(1L);
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(device);
        IotProductDO product = IotProductDO.builder().id(PRODUCT_ID).protocolType("yunfan").deviceType(0).build();
        product.setTenantId(1L);
        when(productMapper.selectById(PRODUCT_ID)).thenReturn(product);
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(null);
        when(valueOps.setIfAbsent(eq(LOCK_KEY), anyString(), any(Duration.class))).thenReturn(true);
        when(commandLogMapper.insert(any(IotYunfanCommandLogDO.class))).thenAnswer(inv -> {
            IotYunfanCommandLogDO record = inv.getArgument(0);
            record.setId(100L);
            return 1;
        });
    }

    private static Map<String, Object> validSetParams() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("installHeight", 150);
        params.put("fallSwitch", 1);
        return params;
    }

    private static IotYunfanCommandLogDO pendingCmd(String type) {
        IotYunfanCommandLogDO cmd = IotYunfanCommandLogDO.builder().id(100L).deviceId(DEVICE_ID)
                .imei(IMEI).commandType(type).payload("{\"version\":\"1.0\"}")
                .status(IotYunfanCommandLogDO.STATUS_PENDING).build();
        cmd.setTenantId(1L);
        cmd.setCreateTime(LocalDateTime.now());
        return cmd;
    }

    // ---------- 提交：set/get 落库 PENDING + 串行锁 + 入队 ----------

    @Test
    void setPropertiesValidWritesPendingLocksAndEnqueues() {
        Long id = service.setProperties(DEVICE_ID, validSetParams());

        assertThat(id).isEqualTo(100L);
        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).insert(captor.capture());
        IotYunfanCommandLogDO inserted = captor.getValue();
        assertThat(inserted.getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_PENDING);
        assertThat(inserted.getCommandType()).isEqualTo(IotYunfanCommandLogDO.TYPE_SET);
        assertThat(inserted.getImei()).isEqualTo(IMEI);
        // FDV6-W 下行值均为字符串
        assertThat(inserted.getPayload()).contains("\"method\":\"set\"")
                .contains("\"installHeight\":\"150\"").contains("\"fallSwitch\":\"1\"");
        assertThat(inserted.getRequestKeys()).contains("installHeight").contains("fallSwitch");
        verify(valueOps).setIfAbsent(eq(LOCK_KEY), eq("100"), any(Duration.class));
        verify(listOps).rightPush(YunfanCommandService.QUEUE_KEY, "100");
    }

    @Test
    void getPropertiesValidWritesPendingGet() {
        Long id = service.getProperties(DEVICE_ID, List.of("installHeight", "online"));

        assertThat(id).isEqualTo(100L);
        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getCommandType()).isEqualTo(IotYunfanCommandLogDO.TYPE_GET);
        assertThat(captor.getValue().getPayload()).contains("\"method\":\"get\"").contains("installHeight");
        verify(listOps).rightPush(YunfanCommandService.QUEUE_KEY, "100");
    }

    // ---------- 门禁：设备/产品/离线/在途 ----------

    @Test
    void dispatchUnknownDeviceRejected() {
        when(deviceMapper.selectById(999L)).thenReturn(null);
        assertThatThrownBy(() -> service.setProperties(999L, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_001L)); // YUNFAN_DEVICE_NOT_EXISTS
        verifyNoInteractions(commandLogMapper);
    }

    @Test
    void dispatchInvalidImeiRejected() {
        IotDeviceDO device = IotDeviceDO.builder().id(DEVICE_ID).productId(PRODUCT_ID)
                .externalDeviceId("bad imei!").deviceType(0).state(1).build();
        device.setTenantId(1L);
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(device);
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_002L)); // YUNFAN_DEVICE_IMEI_INVALID
        verifyNoInteractions(commandLogMapper);
    }

    @Test
    void dispatchNonYunfanProductRejected() {
        IotProductDO product = IotProductDO.builder().id(PRODUCT_ID).protocolType("mqtt").deviceType(0).build();
        when(productMapper.selectById(PRODUCT_ID)).thenReturn(product);
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_003L)); // YUNFAN_PRODUCT_TYPE_INVALID
        verify(commandLogMapper, never()).insert(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void dispatchOfflineDeviceRejected() {
        IotDeviceDO device = IotDeviceDO.builder().id(DEVICE_ID).productId(PRODUCT_ID)
                .externalDeviceId(IMEI).deviceType(0).state(2).build(); // OFFLINE
        device.setTenantId(1L);
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(device);
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_007L)); // YUNFAN_DEVICE_OFFLINE
        verify(commandLogMapper, never()).insert(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void idempotentGateRejectsInFlight() {
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(pendingCmd("set"));
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_004L)); // YUNFAN_COMMAND_IN_PROGRESS
        verify(commandLogMapper, never()).insert(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void lockRaceMarksFailAndThrowsInProgress() {
        when(valueOps.setIfAbsent(eq(LOCK_KEY), anyString(), any(Duration.class))).thenReturn(false);
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, validSetParams()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_004L));
        // 竞态失败：本条置 FAIL 审计，不释放他人锁，不入队
        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_FAIL);
        verify(listOps, never()).rightPush(anyString(), anyString());
    }

    // ---------- 模板值域校验（IOT-18 单一事实源） ----------

    @Test
    void setNonWritableKeyRejected() {
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, Map.of("online", 1))) // online 为 r 非 rw
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_006L)); // YUNFAN_COMMAND_PARAM_INVALID
        verify(commandLogMapper, never()).insert(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void setOutOfRangeNumericRejected() {
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, Map.of("installHeight", 999))) // >300
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_006L));
    }

    @Test
    void setInvalidEnumRejected() {
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, Map.of("fallSwitch", 5))) // 仅 0/1
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_006L));
    }

    @Test
    void setEmptyParamsRejected() {
        assertThatThrownBy(() -> service.setProperties(DEVICE_ID, Map.of()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_006L));
    }

    @Test
    void getInvalidKeyRejected() {
        assertThatThrownBy(() -> service.getProperties(DEVICE_ID, List.of("notAProperty")))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_006L));
    }

    // ---------- drain 发布（owner 采集器 tick 回调） ----------

    @Test
    void drainQueuePublishesPendingToSent() {
        when(listOps.leftPop(YunfanCommandService.QUEUE_KEY)).thenReturn("100", (String) null);
        when(commandLogMapper.selectById(100L)).thenReturn(pendingCmd("set"));
        YunfanCommandService.DownlinkPublisher publisher = Mockito.mock(YunfanCommandService.DownlinkPublisher.class);
        when(publisher.publish(eq(IMEI), eq("set"), anyString())).thenReturn(true);

        service.drainQueue(publisher);

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        IotYunfanCommandLogDO update = captor.getValue();
        assertThat(update.getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_SENT);
        assertThat(update.getSentAt()).isNotNull();
        assertThat(update.getTimeoutAt()).isNotNull();
        verify(publisher).publish(eq(IMEI), eq("set"), anyString());
    }

    @Test
    void drainQueuePublishFailMarksFailAndReleasesLock() {
        when(listOps.leftPop(YunfanCommandService.QUEUE_KEY)).thenReturn("100", (String) null);
        when(commandLogMapper.selectById(100L)).thenReturn(pendingCmd("set"));
        YunfanCommandService.DownlinkPublisher publisher = Mockito.mock(YunfanCommandService.DownlinkPublisher.class);
        when(publisher.publish(anyString(), anyString(), anyString())).thenReturn(false);

        service.drainQueue(publisher);

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_FAIL);
        verify(redis).execute(any(DefaultRedisScript.class), anyList(), eq("100")); // 释放锁
    }

    @Test
    void drainQueueSkipsNonPending() {
        when(listOps.leftPop(YunfanCommandService.QUEUE_KEY)).thenReturn("100", (String) null);
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        when(commandLogMapper.selectById(100L)).thenReturn(sent);
        YunfanCommandService.DownlinkPublisher publisher = Mockito.mock(YunfanCommandService.DownlinkPublisher.class);

        service.drainQueue(publisher);

        verify(publisher, never()).publish(anyString(), anyString(), anyString());
        verify(commandLogMapper, never()).updateById(any(IotYunfanCommandLogDO.class));
    }

    // ---------- opt 响应关联 ----------

    @Test
    void markResponseSuccessReleasesLock() {
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(sent);

        service.markResponse(IMEI, "set", "success", "{\"fallSwitch\":\"1\"}");

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_SUCCESS);
        assertThat(captor.getValue().getRespondedAt()).isNotNull();
        assertThat(captor.getValue().getResponse()).contains("fallSwitch");
        verify(redis).execute(any(DefaultRedisScript.class), anyList(), eq("100"));
    }

    @Test
    void markResponseFailMarksFail() {
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(sent);

        service.markResponse(IMEI, "set", "fail", "{}");

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_FAIL);
        assertThat(captor.getValue().getErrorMsg()).isNotBlank();
    }

    @Test
    void markResponseNoInFlightNoop() {
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(null);
        service.markResponse(IMEI, "set", "success", "{}");
        verify(commandLogMapper, never()).updateById(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void markResponseTypeMismatchNoop() {
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        when(commandLogMapper.selectUnfinishedByImei(IMEI)).thenReturn(sent);

        service.markResponse(IMEI, "get", "success", "{}"); // opt=get 但命令是 set

        verify(commandLogMapper, never()).updateById(any(IotYunfanCommandLogDO.class));
    }

    // ---------- 超时 sweep + PENDING 恢复 ----------

    @Test
    void scanTimeoutsSentExpiredGoesTimeout() {
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        sent.setTimeoutAt(LocalDateTime.now().minusSeconds(5));
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_SENT)).thenReturn(List.of(sent));
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_PENDING)).thenReturn(List.of());

        service.scanTimeouts();

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_TIMEOUT);
        verify(redis).execute(any(DefaultRedisScript.class), anyList(), eq("100"));
    }

    @Test
    void scanTimeoutsSentFreshSkipped() {
        IotYunfanCommandLogDO sent = pendingCmd("set");
        sent.setStatus(IotYunfanCommandLogDO.STATUS_SENT);
        sent.setTimeoutAt(LocalDateTime.now().plusSeconds(20));
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_SENT)).thenReturn(List.of(sent));
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_PENDING)).thenReturn(List.of());

        service.scanTimeouts();

        verify(commandLogMapper, never()).updateById(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void scanTimeoutsPendingGraceReenqueues() {
        IotYunfanCommandLogDO pending = pendingCmd("set");
        pending.setCreateTime(LocalDateTime.now().minusSeconds(15)); // >grace(10) 且 <timeout(30)
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_SENT)).thenReturn(List.of());
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_PENDING)).thenReturn(List.of(pending));

        service.scanTimeouts();

        verify(listOps).rightPush(YunfanCommandService.QUEUE_KEY, "100"); // 重新入队恢复
        verify(commandLogMapper, never()).updateById(any(IotYunfanCommandLogDO.class));
    }

    @Test
    void scanTimeoutsPendingNeverPublishedGoesTimeout() {
        IotYunfanCommandLogDO pending = pendingCmd("set");
        pending.setCreateTime(LocalDateTime.now().minusSeconds(40)); // >timeout(30)
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_SENT)).thenReturn(List.of());
        when(commandLogMapper.selectListByStatus(IotYunfanCommandLogDO.STATUS_PENDING)).thenReturn(List.of(pending));

        service.scanTimeouts();

        ArgumentCaptor<IotYunfanCommandLogDO> captor = ArgumentCaptor.forClass(IotYunfanCommandLogDO.class);
        verify(commandLogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(IotYunfanCommandLogDO.STATUS_TIMEOUT);
    }

    // ---------- 查询 ----------

    @Test
    void getCommandNotFoundThrows() {
        when(commandLogMapper.selectById(999L)).thenReturn(null);
        assertThatThrownBy(() -> service.getCommand(999L))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(1_050_016_005L)); // YUNFAN_COMMAND_NOT_EXISTS
    }

    @Test
    void getCommandPageDelegates() {
        YunfanCommandPageReqVO reqVO = new YunfanCommandPageReqVO();
        PageResult<IotYunfanCommandLogDO> page = new PageResult<>(List.of(pendingCmd("set")), 1L);
        when(commandLogMapper.selectPage(reqVO)).thenReturn(page);
        assertThat(service.getCommandPage(reqVO)).isSameAs(page);
    }
}