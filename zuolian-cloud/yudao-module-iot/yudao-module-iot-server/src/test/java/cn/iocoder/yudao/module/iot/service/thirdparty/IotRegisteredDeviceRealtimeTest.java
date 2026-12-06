package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class IotRegisteredDeviceRealtimeTest {
 IotDeviceMapper devices;IotProductMapper products;StringRedisTemplate redis;IotRegisteredDeviceRealtime registry;
 byte[] frame(){return "{\"deviceId\":\"DEV1\",\"payload\":{\"newField\":\"value\",\"heartRate\":72}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);}
 @BeforeEach void init(){
  devices=mock(IotDeviceMapper.class);products=mock(IotProductMapper.class);redis=mock(StringRedisTemplate.class);
  var device=new IotDeviceDO().setId(90L).setDeviceType(3).setDeviceName("DEV1").setProductId(29L);device.setTenantId(1L);
  when(devices.selectList()).thenReturn(List.of(device));when(products.selectById(29L)).thenReturn(new IotProductDO().setId(29L).setThirdPartyConnectionId(5L));
  registry=new IotRegisteredDeviceRealtime(devices,products,redis);registry.reload();
 }
 @AfterEach void stop(){registry.stop();}
 @Test void configuredIdentityPublishesRawUnknownFieldsWithoutReportId(){
  assertThat(registry.publish(1,5,"DEV1",frame()).id()).isEqualTo(90);
  verify(redis).convertAndSend(eq(IotRegisteredDeviceRealtime.CHANNEL),argThat(value->value.toString().contains("newField")&&value.toString().contains("deviceId\":\"90")));
 }
 @Test void wrongTenantConnectionAndUnconfiguredDeviceDoNotPublish(){
  assertThat(registry.publish(2,5,"DEV1",frame())).isNull();assertThat(registry.publish(1,6,"DEV1",frame())).isNull();assertThat(registry.publish(1,5,"UNKNOWN",frame())).isNull();verifyNoInteractions(redis);
 }
 @Test void redisFanoutSwitchStopsLegacyChannelOnly(){
  ReflectionTestUtils.setField(registry,"redisFanout",false);
  assertThat(registry.publish(1,5,"DEV1",frame()).id()).isEqualTo(90);
  verify(redis,never()).convertAndSend(eq(IotRegisteredDeviceRealtime.CHANNEL),anyString());
 }
 @Test void deletionAndStaleSnapshotFailClosed(){
  when(devices.selectList()).thenReturn(List.of());registry.reload();assertThat(registry.publish(1,5,"DEV1",frame())).isNull();
  ReflectionTestUtils.setField(registry,"loadedAt",0L);assertThat(registry.publish(1,5,"DEV1",frame())).isNull();verifyNoInteractions(redis);
 }
 @Test void notificationWaitsForCommit(){
  TransactionSynchronizationManager.initSynchronization();
  try{registry.changed();verifyNoInteractions(redis);for(var sync:TransactionSynchronizationManager.getSynchronizations())sync.afterCommit();verify(redis).convertAndSend(IotRegisteredDeviceRealtime.CHANGED,"changed");}
  finally{TransactionSynchronizationManager.clearSynchronization();}
 }
 @Test void absentOptionalReportAndTimestampDoNotRejectOtherFields()throws Exception{
  var adapter=new ZhongwuyunIotAdapter();String json="{\"deviceId\":\"DEV1\",\"msgType\":\"VITAL_DATA\",\"payload\":{\"heartRate\":72,\"bodyMontion\":0,\"newField\":\"x\"}}";
  var observation=adapter.convert("v1/monitor/devices/DEV1/stream","DEV1",json.getBytes()).orElseThrow();
  assertThat(observation.properties()).containsEntry("heartRate",72.0).containsEntry("bodyMontion",0.0).doesNotContainKey("reportId").doesNotContainKey("sourceTimestamp");
 }
}
