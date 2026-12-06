package cn.iocoder.yudao.module.iot.service.thirdparty;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class IotThirdPartyMonitoringTest {
 IotThirdPartyMonitoringService service; IotThirdPartyMonitoringClient client;
 IotDeviceDO device; IotProductDO product;
 Map<String,String> store; StringRedisTemplate redis; ValueOperations<String,String> ops;
 final java.time.Instant baseTime=java.time.Instant.parse("2026-10-30T00:00:00Z");
 void at(long seconds) { ReflectionTestUtils.setField(service,"clock",java.time.Clock.fixed(baseTime.plusSeconds(seconds),java.time.ZoneOffset.UTC)); }
 void telemetry(long seconds,String report) {
  store.put("iot:third-party:monitor:1:90:telemetry",cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(
   Map.of("receivedAt",baseTime.plusSeconds(seconds).toString(),"reportId",report)));
 }

 @BeforeEach @SuppressWarnings("unchecked") void init() {
  service=new IotThirdPartyMonitoringService(); var devices=mock(IotDeviceMapper.class); var products=mock(IotProductMapper.class);
  var connections=mock(IotThirdPartyConnectionService.class); client=mock(IotThirdPartyMonitoringClient.class);
  redis=mock(StringRedisTemplate.class); ops=mock(ValueOperations.class); store=new HashMap<String,String>();
  at(0);
  when(redis.opsForValue()).thenReturn(ops); when(ops.get(anyString())).thenAnswer(x->store.get(x.getArgument(0)));
  when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
  doAnswer(x->{store.put(x.getArgument(0),x.getArgument(1));return null;}).when(ops).set(anyString(),anyString());
  device=new IotDeviceDO().setId(90L).setProductId(29L).setDeviceType(3).setThirdPartyConnectionId(5L).setExternalDeviceId("DEV1"); device.setTenantId(1L);
  product=new IotProductDO().setId(29L).setDeviceType(3).setStatus(1).setThirdPartyConnectionId(5L);
  when(devices.selectById(90L)).thenReturn(device); when(products.selectById(29L)).thenReturn(product);
  when(connections.get(5L)).thenReturn(new IotThirdPartyConnectionDO().setId(5L).setAdapterType("zhongwuyun").setDeviceIds("DEV1").setStatus(0));
  when(client.adapterType()).thenReturn("zhongwuyun");
  for(var entry:Map.of("devices",devices,"products",products,"connections",connections,"redis",redis,"clients",List.of(client)).entrySet()) ReflectionTestUtils.setField(service,entry.getKey(),entry.getValue());
 }
 // [IOT-DEPLOY] Activation is observed telemetry state, never permission to issue a command.
 @Test void uncertainOldTaskCanStopThenStartANewExactReport() throws Exception {
  service.executeForReport(90L,"start","G-old-report");
  store.put("iot:third-party:monitor:1:90",cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(
      Map.of("status","unknown","reportId","G-old-report")));
  assertThat(service.executeForReport(90L,"stop","G-old-report")).containsEntry("status","stopped");
  assertThat(service.executeForReport(90L,"start","G-new-report")).containsEntry("status","monitoring");
  var order=inOrder(client);
  order.verify(client).execute("start","DEV1","G-old-report");
  order.verify(client).execute("stop","DEV1","G-old-report");
  order.verify(client).execute("start","DEV1","G-new-report");
 }
 @Test void inactiveDeviceCanStartFromAdminBeforeFirstMessage() throws Exception {
  device.setState(0);device.setExternalDeviceId(null);device.setThirdPartyConnectionId(null);device.setDeviceName("DEV1");
  assertThat(service.supportsQuickCheck(90L)).isTrue();
  var started=service.execute(90L,"start");
  assertThat(started.get("status")).isEqualTo("monitoring");
  verify(client).execute(eq("start"),eq("DEV1"),eq(started.get("reportId")));
  assertThat(device.getState()).isZero(); // A command alone must not fabricate online telemetry.
 }
 @Test void inactiveDeviceCanStartExactReportFromApp() throws Exception {
  device.setState(0);
  assertThat(service.executeForReport(90L,"start","G-inactive-app")).containsEntry("status","monitoring").containsEntry("reportId","G-inactive-app");
  verify(client).execute("start","DEV1","G-inactive-app");
 }
 @Test void sameReportAndDuplicateProtection() throws Exception {
  var started=service.execute(90L,"start"); String report=started.get("reportId"); assertThat(report).hasSize(31);
  assertThat(started.get("status")).isEqualTo("monitoring");
  assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("已有监测任务");
  assertThat(service.execute(90L,"stop").get("status")).isEqualTo("stopped"); service.execute(90L,"stop");
  verify(client,times(1)).execute("start","DEV1",report); verify(client,times(1)).execute("stop","DEV1",report);
 }
 @Test void guardUsesReservedReportAndTransportRepeatDoesNotSendAgain() throws Exception {
  String report="G123456789012345678901234567890";
  assertThat(service.executeForReport(90L,"start",report).get("reportId")).isEqualTo(report);
  service.executeForReport(90L,"start",report);
  assertThatThrownBy(()->service.executeForReport(90L,"stop","OTHER")).hasMessageContaining("不一致");
  verify(client,times(1)).execute("start","DEV1",report);
  verify(client,never()).execute(eq("stop"),anyString(),anyString());
 }
 @Test void validReportAcknowledgementCompletesOnlyExactTaskAndAllowsNextDetection() throws Exception {
  String report="G123456789012345678901234567890";
  service.executeForReport(90L,"start",report);
  assertThat(service.acknowledgeReport(90L,"OTHER").get("status")).isEqualTo("stale-report");
  assertThat(service.status(90L).get("status")).isEqualTo("monitoring");
  assertThat(service.acknowledgeReport(90L,report).get("status")).isEqualTo("completed");
  service.acknowledgeReport(90L,report);
  String next="G000000000000000000000000000000";
  service.executeForReport(90L,"start",next);
  verify(client,times(1)).execute("start","DEV1",report);
  verify(client,times(1)).execute("start","DEV1",next);
  verify(client,never()).execute(eq("stop"),anyString(),anyString());
 }
 @Test void normalDeviceAndUnpublishedBlocked() {
  device.setDeviceType(0); assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("仅三方设备");
  device.setDeviceType(3); product.setStatus(0); assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("发布产品"); verifyNoInteractions(client);
 }
 @Test void unknownStopAndMissingDeviceRejected() {
  assertThatThrownBy(()->service.execute(90L,"stop")).hasMessageContaining("没有本平台");
  assertThatThrownBy(()->service.execute(999L,"start")).hasMessageContaining("设备不存在");
 }
 @Test void timeoutPreservesReportForStop() throws Exception {
  doThrow(new java.net.http.HttpTimeoutException("timeout")).when(client).execute(eq("start"),anyString(),anyString());
  assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("未确认成功");
  var state=service.status(90L); assertThat(state.get("status")).isEqualTo("unknown");
  assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("已有监测任务");
  service.execute(90L,"stop"); verify(client).execute("stop","DEV1",state.get("reportId"));
 }

 @Test void manuallyCreatedThirdPartyDeviceUsesProductAndExactWhitelist() throws Exception {
  device.setThirdPartyConnectionId(null).setExternalDeviceId(null).setDeviceName("DEV1");
  assertThat(service.status(90L).get("status")).isEqualTo("idle");
  var state=service.execute(90L,"start"); verify(client).execute("start","DEV1",state.get("reportId"));
  device.setThirdPartyConnectionId(null).setExternalDeviceId(null).setDeviceName("OTHER");
  assertThatThrownBy(()->service.execute(90L,"start")).hasMessageContaining("允许范围");
 }
 @Test void recoveryIsNoOpForIdleHealthyStoppedAndCompleted() throws Exception {
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("not-needed");
  var started=service.execute(90L,"start");
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("not-needed");
  service.execute(90L,"stop");at(200);
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("not-needed");
  store.put("iot:third-party:monitor:1:90:completed",started.get("reportId"));
  assertThat(service.ensureMonitoring(90L).get("status")).isEqualTo("completed");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }
 @Test void timeoutRecoveryReusesReportAndNoDataPreventsRepeatedCommands() throws Exception {
  var start=service.execute(90L,"start");String report=start.get("reportId");at(60);
  var recovered=service.ensureMonitoring(90L);
  assertThat(recovered.get("recoveryAction")).isEqualTo("started");
  assertThat(recovered.get("reportId")).isEqualTo(report);
  assertThat(recovered.get("communicationLevel")).isEqualTo("waiting");
  at(120);assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("awaiting-data");
  at(10000);assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("awaiting-data");
  verify(client,times(2)).execute("start","DEV1",report);
  verify(client,never()).execute(eq("stop"),anyString(),anyString());
 }
 @Test void newDataAllowsLaterRecoveryWithFiveMinuteCooldown() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);service.ensureMonitoring(90L);
  telemetry(61,report);at(121);
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("cooldown");
  at(360);assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("started");
  verify(client,times(3)).execute("start","DEV1",report);
 }
 @Test void recoveryFailurePreservesReportAndDoesNotRetryUnknown() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);
  doThrow(new java.net.http.HttpTimeoutException("timeout")).when(client).execute("start","DEV1",report);
  assertThatThrownBy(()->service.ensureMonitoring(90L)).hasMessageContaining("未确认成功");
  assertThat(service.status(90L)).containsEntry("status","unknown").containsEntry("reportId",report);
  at(10000);assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("not-needed");
  verify(client,times(2)).execute("start","DEV1",report);
 }
 @Test void disabledProductAndSharedCommandLockPreventRecovery() throws Exception {
  service.execute(90L,"start");at(60);product.setStatus(0);
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("disabled");
  product.setStatus(1);when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(false);
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("busy");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }
 @Test void rechecksFreshDataAfterAcquiringCommandLock() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);
  when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenAnswer(x->{telemetry(60,report);return true;});
  assertThat(service.ensureMonitoring(90L).get("recoveryAction")).isEqualTo("not-needed");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }

 @Test void queuedRecoveryCannotStartDifferentReportOrWithoutAuthority() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);
  assertThat(service.ensureMonitoring(90L,"old-report",()->true).get("recoveryAction")).isEqualTo("stale-context");
  assertThat(service.ensureMonitoring(90L,report,()->false).get("recoveryAction")).isEqualTo("stale-context");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }
 @Test void checksQueuedReportAndConfigurationAgainUnderLock() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);
  when(ops.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenAnswer(x->{product.setStatus(0);return true;});
  assertThat(service.ensureMonitoring(90L,report,()->true).get("recoveryAction")).isEqualTo("disabled");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }
 @Test void lateAuthorityLossRestoresTaskWithoutConsumingRecoveryBudget() throws Exception {
  String report=service.execute(90L,"start").get("reportId");at(60);
  var calls=new java.util.concurrent.atomic.AtomicInteger();
  assertThat(service.ensureMonitoring(90L,report,()->calls.incrementAndGet()<3).get("recoveryAction")).isEqualTo("stale-context");
  assertThat(service.status(90L)).containsEntry("status","monitoring").doesNotContainKey("recoveryAttemptedAt");
  verify(client,times(1)).execute(eq("start"),anyString(),anyString());
 }

 @Test void realHttpEncodingAndSupplierRejection() throws Exception {
  var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
  var path=new java.util.concurrent.atomic.AtomicReference<String>();
  var body=new java.util.concurrent.atomic.AtomicReference<String>();
  var reply=new java.util.concurrent.atomic.AtomicReference<>("{\"code\":200,\"flag\":true,\"data\":{\"status\":1,\"reportId\":\"R1\"}}");
  server.createContext("/",e->{path.set(e.getRequestURI().getPath());body.set(new String(e.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));byte[] out=reply.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);e.sendResponseHeaders(200,out.length);e.getResponseBody().write(out);e.close();});server.start();
  try {
   var vendor=new ZhongwuyunMonitoringClient();var env=new org.springframework.mock.env.MockEnvironment()
    .withProperty("guard.monitoring.signing-hypothesis","HMAC_SHA256_FIXED_PREFIX")
    .withProperty("guard.zhongwuyun.http.app-key","test-key").withProperty("guard.zhongwuyun.http.app-secret","test-secret")
    .withProperty("guard.zhongwuyun.http.base-url","http://127.0.0.1:"+server.getAddress().getPort())
    .withProperty("guard.zhongwuyun.http.allow-insecure-http","true");
   ReflectionTestUtils.setField(vendor,"environment",env);
   ReflectionTestUtils.setField(vendor,"exchangeLog",mock(cn.iocoder.yudao.framework.common.util.integration.JdbcIntegrationExchangeLog.class));
   vendor.execute("start","DEV1","R1");
   assertThat(path.get()).isEqualTo("/openapi/v2/monitoring/start");
   assertThat(cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseTree(body.get()).path("serialNo").asText()).isEqualTo("DEV1");
   reply.set("{\"code\":200,\"flag\":true,\"data\":{\"status\":1,\"serialNo\":\"DEV1\"}}");
   vendor.execute("stop","DEV1","R1");assertThat(path.get()).endsWith("/stop");
   assertThat(cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseTree(body.get()).path("reportId").asText()).isEqualTo("R1");
   reply.set("{\"code\":401,\"flag\":false}");assertThatThrownBy(()->vendor.execute("start","DEV1","R1")).hasMessageContaining("未确认");
   env.setProperty("guard.monitoring.signing-hypothesis","");assertThatThrownBy(vendor::validateConfiguration).hasMessageContaining("尚未启用");
  } finally {server.stop(0);}
 }
}
