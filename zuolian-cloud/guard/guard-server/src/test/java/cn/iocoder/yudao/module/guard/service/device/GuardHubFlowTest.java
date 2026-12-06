package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import cn.iocoder.yudao.module.iot.api.guard.*;
import cn.iocoder.yudao.module.im.api.ImGuardDeviceApi;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** [IOT-DEPLOY] Control-hub screen flow tests (11 design U1-U6): H2 transaction + mocked IoT API,
 * never a real device command. Covers X-Hub-Id resolution (hub-identity), H1/H2 hub-scoped views,
 * H3 device-scoped history with reportUrl, H4 hub-originated sessions (member_id=0) reusing the
 * member state machine, and the member/hub visibility split (member owned() 403s hub sessions). */
class GuardHubFlowTest {
    GuardDeviceRepository repo;GuardDeviceService service;GuardCallbackInbox inbox;IotGuardDeviceApi iot;ImGuardDeviceApi imGuard;
    String subject;static final String HUB="XXSH2026110001";
    GuardDeviceService.HubContext ctx;

    @BeforeEach void setup() throws Exception {
        var source=new DriverManagerDataSource("jdbc:h2:mem:guardHub"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        repo=new GuardDeviceRepository(source);inbox=new GuardCallbackInbox(source);
        for(String file:List.of("20261104_guard_device_app.sql","guard_callback_inbox.sql")) {
            String ddl=Files.readString(Path.of("../sql/mysql",file)).replaceAll("(?m)^--.*$","")
                .replaceAll("CHARACTER SET ascii COLLATE ascii_bin","")
                .replaceAll("(?i)ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","")
                .replaceAll("\\bJSON\\b","LONGTEXT");
            for(String sql:ddl.split(";"))
                if(!sql.isBlank() && !sql.trim().matches("(?i)(SET @|PREPARE |EXECUTE |DEALLOCATE ).*")) repo.jdbc.execute(sql);
        }
        repo.jdbc.execute("ALTER TABLE guard_device_subject ADD COLUMN IF NOT EXISTS hub_device_id BIGINT NULL");
        iot=mock(IotGuardDeviceApi.class);
        imGuard=mock(ImGuardDeviceApi.class);
        var env=new MockEnvironment().withProperty("guard.device.iot-service-key","unit-test-key-32-characters-long-only");
        // IoT-side behavior mirrors IotGuardDeviceApiImpl: unknown XXSH -> identity with null ids
        // (service.hub's 401 fallback); the onboarded hub device is id 80 in tenant 1; bound device 90
        // is quick-check capable under hub 80. The any() default returns a null-id identity instead
        // of throwing: a thenThrow stubbing would also fire while the specific eq() stubbing registers
        // (the registration call matches any() too), killing setup with the very 401 we stub.
        when(iot.hubIdentity(anyString(),any()))
            .thenReturn(CommonResult.success(new IotGuardDeviceApi.HubIdentity(null,null,null)));
        when(iot.hubIdentity(anyString(),eq(new IotGuardDeviceApi.HubQuery(HUB))))
            .thenReturn(CommonResult.success(new IotGuardDeviceApi.HubIdentity(80L,1L,null)));
        var hubDevice=new IotGuardDeviceSnapshot("80","中控",2,1,"77",null,HUB,true,Map.of(),Map.of(),null,null);
        when(iot.snapshots(anyString(),eq(List.of(80L)),eq(1L))).thenReturn(CommonResult.success(List.of(hubDevice)));
        var device=new IotGuardDeviceSnapshot("90","睡测仪",3,1,"29",null,"SN90",true,
            Map.of("heartRate",new IotGuardDeviceSnapshot.Metric(73,1793343408451L,"bpm")),Map.of(),"SMART_SLEEP_MONITOR",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(device)));
        // 2026-11-14 统一绑定规则：assign/bindSubjectDevice 绑定前判中控；此库设备 90 为普通设备
        // （null data），subject 行已有 hub 80，绑定行复制 80。未桩时 Mockito 返回 null 会 NPE，
        // 必须全局兜底。
        when(iot.hubIdentityById(anyString(),anyLong(),anyLong())).thenReturn(CommonResult.success(null));
        // 2026-11-15 admin assign 手输编号（SN 优先解析）：全局默认桩 = SN 未命中，纯数字输入走
        // 平台 id 兜底 snapshots(List.of(id))；未桩时 Mockito 返回 null 会 NPE，必须全局兜底。
        when(iot.snapshotsBySerial(anyString(),anyList(),anyLong())).thenReturn(CommonResult.success(List.of()));
        when(iot.command(anyString(),any(),eq(1L))).thenAnswer(call->{
            IotGuardDeviceApi.Command cmd=call.getArgument(1);
            return CommonResult.success(Map.of("reportId",cmd.reportId(),"status","start".equals(cmd.action())?"monitoring":"stopped"));
        });
        service=new GuardDeviceService();
        ReflectionTestUtils.setField(service,"repo",repo);
        ReflectionTestUtils.setField(service,"iot",iot);
        ReflectionTestUtils.setField(service,"imGuard",imGuard);
        ReflectionTestUtils.setField(service,"environment",env);
        ReflectionTestUtils.setField(service,"realtimeRedis",mock(org.springframework.data.redis.core.StringRedisTemplate.class));
        ReflectionTestUtils.setField(service,"realtimeTopicPrefix","guard/realtime/v1");
        // Admin-side onboarding (existing 10-design flow): subject under hub 80, device 90 bound —
        // the binding row copies the subject's hub, exactly like production data would look.
        subject=service.createMemberSubject(1,100,80L,"爸爸");
        service.assign(1,"90",subject);
        ctx=service.hub(HUB);
    }
    @Test void hubResolutionRejectsMissingAndUnknownDevice() {
        assertThatThrownBy(()->service.hub(null)).isInstanceOf(ServiceException.class).hasMessageContaining("X-Hub-Id");
        assertThatThrownBy(()->service.hub(" ")).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->service.hub("XXSH0000000099")).isInstanceOf(ServiceException.class)
            .hasMessageContaining("未建档").extracting("code").isEqualTo(401);
        assertThat(ctx.hub()).isEqualTo(80L);
        assertThat(ctx.tenant()).isEqualTo(1L);
        assertThat(ctx.deviceName()).isEqualTo(HUB);
    }
    @Test void h1DevicesListBoundDevicesWithTopicAndSnapshot() {
        var view=service.hubDevices(ctx);
        assertThat(view.get("hub")).isEqualTo(HUB);
        var subjects=(List<?>)view.get("subjects");
        assertThat(subjects).hasSize(1);
        var row=(Map<?,?>)subjects.get(0);
        assertThat(row.get("subjectId")).isEqualTo(subject);
        assertThat(row.get("name")).isEqualTo("爸爸");
        var devices=(List<?>)row.get("devices");
        assertThat(devices).hasSize(1);
        var d=(Map<?,?>)devices.get(0);
        assertThat(d.get("deviceId")).isEqualTo("90");
        assertThat(d.get("available")).isEqualTo(true);
        assertThat(d.get("mqttTopic")).isEqualTo("guard/realtime/v1/90");
        var metrics=(Map<?,?>)d.get("metrics");
        var heart=(IotGuardDeviceSnapshot.Metric)metrics.get("heartRate");
        assertThat(((Number)heart.value()).intValue()).isEqualTo(73);
        assertThat(heart.observedAt()).isEqualTo(1793343408451L);
    }
    @Test void h2SubjectsReturnHubScope() {
        var view=service.hubSubjectsView(ctx);
        assertThat(view.get("hub")).isEqualTo(HUB);
        var subjects=(List<?>)view.get("subjects");
        assertThat(subjects).hasSize(1);
        assertThat(((Map<?,?>)subjects.get(0)).get("name")).isEqualTo("爸爸");
    }
    @Test void h4StartStoresHubOriginSessionAndMemberViewStaysIsolated() {
        var started=service.hubStart(ctx,90,"hub-req-1");
        String id=started.get("sessionId").toString();
        assertThat(started.get("startStatus")).isEqualTo("STARTED");
        // Hub origin: member_id=0, subject copied from the binding row, device 90.
        assertThat(repo.jdbc.queryForObject("SELECT member_id FROM guard_quick_check_session WHERE session_id=?",Long.class,id)).isEqualTo(0L);
        assertThat(repo.jdbc.queryForObject("SELECT subject_id FROM guard_quick_check_session WHERE session_id=?",String.class,id)).isEqualTo(subject);
        // Idempotent X-Request-Id: repeat start returns the same session, one physical command.
        var again=service.hubStart(ctx,90,"hub-req-1");
        assertThat(again.get("sessionId")).isEqualTo(id);
        verify(iot,times(1)).command(anyString(),argThat(cmd->"start".equals(cmd.action())),eq(1L));
        // Member visibility split (D14): the member's owned() view 403s the hub session and the
        // member history does not list it — H3 is the hub screen's only entry for hub sessions.
        assertThatThrownBy(()->service.status(1,100,id)).isInstanceOf(ServiceException.class);
        assertThat(service.history(1,100,90,1,20)).isEmpty();
        // Hub status reads the same session fine.
        assertThat(service.hubStatus(ctx,id).get("sessionId")).isEqualTo(id);
        // An unbound device is invisible to the hub (D11: no binding row -> 403).
        assertThatThrownBy(()->service.hubStart(ctx,91,"hub-req-2"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("未绑定守护对象");
    }
    @Test void h3HistoryShowsDeviceScopedSessionsAndReportUrl() {
        var started=service.hubStart(ctx,90,"hub-his-1");
        String id=started.get("sessionId").toString(),report=started.get("reportId").toString();
        var page=service.hubHistoryView(ctx,90,1,20);
        assertThat(((Number)page.get("total")).longValue()).isEqualTo(1);
        var list=(List<?>)page.get("list");
        assertThat(list).hasSize(1);
        var row=(Map<?,?>)list.get(0);
        assertThat(row.get("sessionId")).isEqualTo(id);
        assertThat(row.get("reportUrl")).isNull();
        // COMPLETED RESULT callback -> reportUrl on the hub history row (same inbox rule as the app).
        String url="http://healthtest.woosleep.cn/web/quickCheckReport?reportId="+report;
        inbox.save("hub-result","RESULT","SN90",report,
            "{\"serialNo\":\"SN90\",\"reportId\":\""+report+"\",\"reportType\":\"SLEEP\",\"reportUrl\":\""+url+"\",\"timestamp\":1,\"status\":\"COMPLETED\"}");
        row=(Map<?,?>)((List<?>)service.hubHistoryView(ctx,90,1,20).get("list")).get(0);
        assertThat(row.get("reportUrl")).isEqualTo(url);
    }
    @Test void hubScopeIsolationRejectsCrossHubProbes() {
        var started=service.hubStart(ctx,90,"hub-scope-1");
        String id=started.get("sessionId").toString();
        var stranger=new GuardDeviceService.HubContext("XXSH2026110099",99L,1L);
        assertThatThrownBy(()->service.hubHistoryView(stranger,90,1,20))
            .isInstanceOf(ServiceException.class).hasMessageContaining("不属于该主控");
        assertThatThrownBy(()->service.hubStart(stranger,90,"hub-scope-2"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("不属于该主控");
        assertThatThrownBy(()->service.hubStatus(stranger,id)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->service.hubStop(stranger,id,1)).isInstanceOf(ServiceException.class);
    }
    @Test void hubStopRespectsVersionGuardAndConfirms() {
        var started=service.hubStart(ctx,90,"hub-stop-1");
        String id=started.get("sessionId").toString();
        int version=((Number)started.get("version")).intValue();
        assertThatThrownBy(()->service.hubStop(ctx,id,version+999))
            .isInstanceOf(ServiceException.class).hasMessageContaining("状态已变化");
        var stopped=service.hubStop(ctx,id,version);
        assertThat(stopped.get("lifecycleStatus")).isEqualTo("STOPPED");
        // A second stop on a terminal session is a no-op returning the same view.
        var repeated=service.hubStop(ctx,id,((Number)stopped.get("version")).intValue());
        assertThat(repeated.get("lifecycleStatus")).isEqualTo("STOPPED");
    }
    // ---- H7 im/token (14 design §2.2): shadow-member WS token, key-gated, friend self-heal ----
    @Test void hubImTokenWithoutKeyFailsExplicitly() {
        // setup env carries only iot-service-key: im-service-key missing -> 503 explicit failure
        // (a device actively requesting the channel must know the feature is not ready).
        assertThatThrownBy(()->service.hubImToken(ctx)).isInstanceOf(ServiceException.class)
            .hasMessageContaining("IM设备通道凭据").extracting("code").isEqualTo(503);
        verifyNoInteractions(imGuard);
    }
    @Test void hubImTokenIssuesShadowTokenAndBefriendsHousehold() {
        ReflectionTestUtils.setField(service,"environment",new MockEnvironment()
            .withProperty("guard.device.iot-service-key","unit-test-key-32-characters-long-only")
            .withProperty("guard.device.im-service-key","im-unit-test-key-32-characters-long!"));
        when(imGuard.deviceToken(anyString(),eq(1L),eq(new ImGuardDeviceApi.DeviceTokenQuery(HUB))))
            .thenReturn(CommonResult.success(new ImGuardDeviceApi.DeviceToken(555L,"shadow-token",1793343408451L)));
        var view=service.hubImToken(ctx);
        assertThat(view.get("memberId")).isEqualTo(555L);
        assertThat(view.get("accessToken")).isEqualTo("shadow-token");
        assertThat(view.get("expiresTime")).isEqualTo(1793343408451L);
        // Tenant + deviceName come from the X-Hub-Id resolution (HubContext), never request headers.
        verify(imGuard).deviceToken(anyString(),eq(1L),eq(new ImGuardDeviceApi.DeviceTokenQuery(HUB)));
        // Self-heal: household member (owner 100) befriended, displayName = guarded subject name.
        verify(imGuard).bindFriend(anyString(),eq(1L),eq(new ImGuardDeviceApi.BindFriendQuery(100L,HUB,"爸爸")));
    }
    @Test void hubImTokenSurvivesFriendBindFailure() {
        ReflectionTestUtils.setField(service,"environment",new MockEnvironment()
            .withProperty("guard.device.iot-service-key","unit-test-key-32-characters-long-only")
            .withProperty("guard.device.im-service-key","im-unit-test-key-32-characters-long!"));
        when(imGuard.bindFriend(anyString(),anyLong(),any())).thenThrow(new RuntimeException("im transient down"));
        when(imGuard.deviceToken(anyString(),eq(1L),any()))
            .thenReturn(CommonResult.success(new ImGuardDeviceApi.DeviceToken(555L,"shadow-token",1793343408451L)));
        // Friend补建 failure only warns; token issuance must not be blocked (14 design §2.2).
        assertThat(service.hubImToken(ctx).get("accessToken")).isEqualTo("shadow-token");
    }
}
