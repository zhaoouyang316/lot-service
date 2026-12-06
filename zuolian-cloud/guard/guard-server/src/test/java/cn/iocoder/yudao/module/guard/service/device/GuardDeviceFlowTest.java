package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.GuardSimpleReportClient;
import cn.iocoder.yudao.module.iot.api.guard.*;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** H2 transaction + mocked provider/RPC tests. Never sends a real device command. */
class GuardDeviceFlowTest {
    GuardDeviceRepository repo;GuardDeviceService service;GuardQuickCheckWorker worker;
    GuardSimpleReportClient reports;IotGuardDeviceApi iot;GuardCallbackInbox inbox;
    String subject; final ObjectMapper json=new ObjectMapper();
    @BeforeEach void setup() throws Exception {
        var source=new DriverManagerDataSource("jdbc:h2:mem:guard"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        repo=new GuardDeviceRepository(source);inbox=new GuardCallbackInbox(source);
        for(String file:List.of("20261104_guard_device_app.sql","guard_callback_inbox.sql")) {
            String ddl=Files.readString(Path.of("../sql/mysql",file)).replaceAll("(?m)^--.*$","")
                .replaceAll("CHARACTER SET ascii COLLATE ascii_bin","")
                .replaceAll("(?i)ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","")
                .replaceAll("\\bJSON\\b","LONGTEXT");
            // Tail "column upgrade" statements are MySQL-only idempotent migrations (SET @ddl/PREPARE/EXECUTE);
            // the fresh CREATE statements above already contain those columns on H2, so skip them.
            for(String sql:ddl.split(";"))
                if(!sql.isBlank() && !sql.trim().matches("(?i)(SET @|PREPARE |EXECUTE |DEALLOCATE ).*")) repo.jdbc.execute(sql);
        }
        // 20261107_guard_subject_hub.sql is a MySQL idempotent migration (SET @ddl form); H2 gets the
        // same column directly here so mySubjects (hub_device_id) matches the production schema.
        repo.jdbc.execute("ALTER TABLE guard_device_subject ADD COLUMN IF NOT EXISTS hub_device_id BIGINT NULL");
        // 2026-11-14 统一绑定规则：设备 90 为普通设备，守护对象行需先有主控 —— admin 绑定直传
        // hubOverride 80（repo 层不查 IoT；service 层的判定由下面 hubIdentityById mock 承担），
        // 爸爸.hub=80，绑定行复制 80。
        subject=repo.createSubject(1,"爸爸");repo.assign(1,90,subject,80L);repo.grant(1,subject,100,true);
        iot=mock(IotGuardDeviceApi.class);reports=mock(GuardSimpleReportClient.class);
        var env=new MockEnvironment().withProperty("guard.device.iot-service-key","unit-test-key-32-characters-long-only");
        var snapshot=new IotGuardDeviceSnapshot("90","睡测仪",3,1,"29",null,"SN90",true,Map.of(),Map.of(),"SMART_SLEEP_MONITOR",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot)));
        // 2026-11-14 统一绑定规则默认桩：null data = 普通设备（具体测试用 eq(92L)/eq(93L) 覆盖为中控）。
        // 未桩定时 Mockito 返回 null CommonResult，getCheckedData() 会 NPE，所以必须全局兜底。
        when(iot.hubIdentityById(anyString(),anyLong(),anyLong())).thenReturn(CommonResult.success(null));
        // 2026-11-15 admin assign 手输编号（SN 优先解析）：setup 全局默认桩 = SN 未命中（纯数字输入
        // 走平台 id 兜底 snapshots(List.of(id))）；具体测试方法内用 eq(List.of("SNxx")) 后注册覆盖为
        // SN 直连命中。未桩时 Mockito 返回 null 会 NPE，必须全局兜底（同 hubIdentityById 规则）。
        when(iot.snapshotsBySerial(anyString(),anyList(),anyLong())).thenReturn(CommonResult.success(List.of()));
        when(iot.ensureSubscription(anyString(),anyLong(),anyLong())).thenAnswer(call->CommonResult.success(
            new IotGuardDeviceApi.Subscription(call.getArgument(1),5L,false,"PENDING")));
        when(iot.command(anyString(),any(),eq(1L))).thenAnswer(call->{
            IotGuardDeviceApi.Command cmd=call.getArgument(1);
            return CommonResult.success(Map.of("reportId",cmd.reportId(),"status","start".equals(cmd.action())?"monitoring":"stop".equals(cmd.action())?"stopped":"completed"));
        });
        service=new GuardDeviceService();worker=new GuardQuickCheckWorker();
        for(Object bean:List.of(service,worker)) {
            ReflectionTestUtils.setField(bean,"repo",repo);ReflectionTestUtils.setField(bean,"iot",iot);
            ReflectionTestUtils.setField(bean,"environment",env);
        }
        ReflectionTestUtils.setField(worker,"client",reports);
        ReflectionTestUtils.setField(service,"realtimeRedis",mock(org.springframework.data.redis.core.StringRedisTemplate.class));
    }
    @Test void appHubRebindReplacesOnlyOldRelationAndKeepsHistoryAndTenantIsolation() {
        repo.jdbc.execute("CREATE UNIQUE INDEX uk_test_subject_hub ON guard_device_subject(tenant_id,hub_device_id)");
        var session=repo.reserve(1,100,90,subject,"SN90","before-hub-rebind");
        String sessionId=session.get("session_id").toString();
        repo.jdbc.update("INSERT INTO guard_quick_check_report(session_id,tenant_id,raw_response,report_data,fetched_at) VALUES (?,?,?,?,?)",sessionId,1,"{}","{\"score\":80}",GuardDeviceRepository.now());
        String target=service.createMySubject(1,100,"爷爷").get("subjectId").toString();
        repo.assign(1,91,target,81L);
        String otherTenant=repo.createSubject(2,"隔离租户");
        repo.assign(2,190,otherTenant,80L);
        var hub=new IotGuardDeviceSnapshot("80","主控",2,1,"77",null,"XXSH2026110001",true,Map.of(),Map.of(),"GUARD_HUB",null);
        when(iot.snapshotsBySerial(anyString(),eq(List.of("XXSH2026110001")),eq(1L)))
            .thenReturn(CommonResult.success(List.of(hub)));
        assertThat(service.bindMySubjectHub(1,100,target,"XXSH2026110001").get("hubDeviceId")).isEqualTo(80L);
        service.bindMySubjectHub(1,100,target,"XXSH2026110001"); // idempotent
        assertThat(repo.subjectHub(1,subject)).isNull();
        assertThat(repo.deviceHub(1,90)).isNull();
        assertThat(repo.subjectHub(1,target)).isEqualTo(80L);
        assertThat(repo.deviceHub(1,91)).isEqualTo(80L);
        assertThat(repo.subjectHub(2,otherTenant)).isEqualTo(80L);
        assertThat(repo.deviceHub(2,190)).isEqualTo(80L);
        assertThat(repo.jdbc.queryForObject("SELECT subject_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=90",String.class)).isEqualTo(subject);
        assertThat(repo.session(1,sessionId)).isNotEmpty();
        assertThat(repo.report(1,sessionId).get("report_data")).isEqualTo("{\"score\":80}");
        assertThat(repo.hubSubjects(1,80L)).extracting(row->row.get("subjectId")).containsExactly(target);
        assertThatThrownBy(()->service.bindMySubjectHub(1,101,target,"XXSH2026110001"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("不属于当前用户");
        assertThatThrownBy(()->service.bindMySubjectHub(2,100,target,"XXSH2026110001"))
            .isInstanceOf(ServiceException.class);
        assertThat(repo.subjectHub(1,target)).isEqualTo(80L);
    }
    @Test void quickCheckPageQueriesCurrentSubjectWithBothReportFilters() {
        var own=repo.reserve(1,100,90,subject,"SN90","history-own");
        String sid=own.get("session_id").toString();
        repo.jdbc.update("UPDATE guard_quick_check_session SET active_device_id=NULL WHERE tenant_id=1 AND session_id=?",sid);
        repo.reserve(1,101,90,subject,"SN90","history-other-member");
        assertThat(repo.history(1,100,90,1,20,false)).singleElement()
            .satisfies(row->assertThat(row.get("session_id")).isEqualTo(sid));
        assertThat(repo.history(1,100,90,2,20,false)).isEmpty();
        assertThat(repo.history(1,100,90,1,20,true)).isEmpty();
        repo.jdbc.update("UPDATE guard_quick_check_session SET report_status='REPORT_READY' WHERE tenant_id=1 AND session_id=?",sid);
        assertThat(repo.history(1,100,90,1,20,true)).isEmpty();
        repo.jdbc.update("INSERT INTO guard_quick_check_report(session_id,tenant_id,raw_response,report_data,fetched_at) VALUES (?,?,?,?,?)",sid,1,"{}","{}",GuardDeviceRepository.now());
        assertThat(repo.history(1,100,90,1,20,true)).hasSize(1);
        assertThatThrownBy(()->repo.history(2,100,90,1,20,false)).isInstanceOf(ServiceException.class);
        String next=repo.createSubject(1,"换绑后");
        repo.assign(1,90,next,81L);repo.grant(1,next,100,true);
        assertThat(repo.history(1,100,90,1,20,false)).isEmpty();
    }
    @Test void addingThirdPartyDeviceEnsuresSubscriptionAndRetryDoesNotStartMonitoring() {
        var snapshot=new IotGuardDeviceSnapshot("99","坐垫",3,0,"35",null,"Z4U525050178",false,Map.of(),Map.of(),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshotsBySerial(anyString(),eq(List.of("Z4U525050178")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot)));
        when(iot.ensureSubscription(anyString(),eq(99L),eq(1L)))
            .thenReturn(CommonResult.error(503,"订阅配置暂不可用"))
            .thenReturn(CommonResult.success(new IotGuardDeviceApi.Subscription(99L,5L,true,"PENDING")));
        assertThatThrownBy(()->service.bindDevice(1,100,"Z4U525050178")).isInstanceOf(ServiceException.class).hasMessageContaining("订阅配置暂不可用");
        assertThat(service.bindDevice(1,100,"Z4U525050178").get("subscriptionState")).isEqualTo("PENDING");
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND member_id=100 AND device_id=99",Long.class)).isEqualTo(1);
        verify(iot,times(2)).ensureSubscription(anyString(),eq(99L),eq(1L));
        verify(iot,never()).command(anyString(),any(),anyLong());
    }
    @Test void addingNativeDeviceDoesNotChangeSupplierSubscriptions() {
        var nativeDevice=new IotGuardDeviceSnapshot("99","直连",0,0,"35",null,"SN99",false,Map.of(),Map.of(),null,null);
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN99")),eq(1L))).thenReturn(CommonResult.success(List.of(nativeDevice)));
        service.bindDevice(1,100,"SN99");
        verify(iot,never()).ensureSubscription(anyString(),anyLong(),anyLong());
        verify(iot,never()).command(anyString(),any(),anyLong());
    }
    @Test void inactiveAuthorizedDeviceCanStartQuickCheck() {
        var inactive=new IotGuardDeviceSnapshot("90","未激活坐垫",3,0,"29",null,"SN90",true,Map.of(),Map.of(),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(inactive)));
        var started=service.start(1,100,90,"inactive-quick-check");
        assertThat(started.get("startStatus")).isEqualTo("STARTED");
        verify(iot).command(anyString(),argThat(cmd->cmd.deviceId()==90L && "start".equals(cmd.action())),eq(1L));
    }
    @Test void duplicateStartCallsPhysicalCommandOnceAndConflictingRequestIsRejected() {
        var first=service.start(1,100,90,"request-1");var again=service.start(1,100,90,"request-1");
        assertThat(again.get("reportId")).isEqualTo(first.get("reportId"));
        String sessionId=first.get("sessionId").toString();
        assertThat(sessionId).matches("[a-f0-9]{32}");
        assertThat(again.get("sessionId")).isEqualTo(sessionId);
        assertThat(repo.session(1,sessionId).get("id")).isEqualTo(sessionId);
        assertThat(service.status(1,100,sessionId).get("startStatus")).isEqualTo("STARTED");
        assertThat(service.history(1,100,90,1,20).get(0).get("sessionId")).isEqualTo(sessionId);
        verify(iot,times(1)).command(anyString(),any(),eq(1L));
        assertThatThrownBy(()->service.start(1,100,90,"new-request")).isInstanceOf(ServiceException.class);
    }
    @Test void weisensingDeviceBindEchoesProtocolTypeForBleRouting() {
        // 2026-11-17 BLE 配网分流：App 按 protocolType=weisensing 跳蓝牙配网页；绑定/幂等行为与普通设备一致。
        var snapshot94=new IotGuardDeviceSnapshot("94","维森床垫",0,2,"37",null,"SN94",false,Map.of(),Map.of(),null,"weisensing");
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN94")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot94)));
        var view=service.bindDevice(1,100,"SN94");
        assertThat(view.get("protocolType")).isEqualTo("weisensing");
        assertThat(view.get("productId")).isEqualTo("37");
        assertThat(view.get("deviceId")).isEqualTo("94");
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND member_id=100 AND device_id=94",Long.class)).isEqualTo(1);
    }
    @Test void deviceSharingDoesNotShareReportsAndRevocationIsImmediate() {
        var started=service.start(1,100,90,"privacy");String session=started.get("sessionId").toString();
        repo.grant(1,subject,101,true);repo.access(1,101,90);
        assertThatThrownBy(()->service.report(1,101,session)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->service.report(2,100,session)).isInstanceOf(ServiceException.class);
        repo.grant(1,subject,100,false);
        assertThatThrownBy(()->service.status(1,100,session)).isInstanceOf(ServiceException.class);
    }
    @Test void nativeGatewayDoesNotGrantItsChildren() {
        assertThatThrownBy(()->repo.access(1,100,91)).isInstanceOf(ServiceException.class);
        assertThat(repo.deviceCount(1,100)).isEqualTo(1);
    }
    @Test void grantRolePersistsAndLegacyGrantKeepsExistingRole() {
        repo.grant(1,subject,101,true,"OWNER");
        assertThat(repo.jdbc.queryForObject("SELECT role FROM guard_subject_member WHERE tenant_id=1 AND subject_id=? AND member_id=101",String.class,subject)).isEqualTo("OWNER");
        repo.grant(1,subject,101,false);
        assertThat(repo.jdbc.queryForObject("SELECT role FROM guard_subject_member WHERE tenant_id=1 AND subject_id=? AND member_id=101",String.class,subject)).isEqualTo("OWNER");
        assertThat(repo.jdbc.queryForObject("SELECT enabled FROM guard_subject_member WHERE tenant_id=1 AND subject_id=? AND member_id=101",Integer.class,subject)).isEqualTo(0);
        assertThat(repo.jdbc.queryForObject("SELECT role FROM guard_subject_member WHERE tenant_id=1 AND subject_id=? AND member_id=100",String.class,subject)).isEqualTo("MEMBER");
        assertThatThrownBy(()->repo.grant(1,subject,101,true,"ADMIN")).isInstanceOf(ServiceException.class);
    }
    @Test void twoStepBindFlowPersistsAndIsolatesOwnership() {
        var snapshot91=new IotGuardDeviceSnapshot("91","床垫",3,1,"29",null,"SN91",true,Map.of(),Map.of(),"SMART_SLEEP_MONITOR",null);
        var snapshot90=new IotGuardDeviceSnapshot("90","睡测仪",3,1,"29",null,"SN90",true,Map.of(),Map.of(),"SMART_SLEEP_MONITOR",null);
        var snapshot92=new IotGuardDeviceSnapshot("92","中控X",2,1,"77",null,"SN92",true,Map.of(),Map.of(),"GUARD_HUB",null);
        var snapshot93=new IotGuardDeviceSnapshot("93","中控Y",2,1,"77",null,"SN93",true,Map.of(),Map.of(),"GUARD_HUB",null);
        when(iot.snapshotsBySerial(anyString(),eq(List.of("91")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("90")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot90)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("92")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot92)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("93")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot93)));
        // Step-2 binding re-reads the snapshot by platform id, not serial label.
        when(iot.snapshots(anyString(),eq(List.of(91L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        when(iot.snapshots(anyString(),eq(List.of(92L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot92)));
        when(iot.snapshots(anyString(),eq(List.of(93L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot93)));
        // 2026-11-14 统一绑定规则：中控判定走 IoT hubIdentityById（92/93 为 guardHub 产品；90/91
        // 走 setup 的 anyLong 默认桩 = 普通设备）。
        when(iot.hubIdentityById(anyString(),eq(92L),eq(1L))).thenReturn(CommonResult.success(new IotGuardDeviceApi.HubIdentity(92L,1L,null)));
        when(iot.hubIdentityById(anyString(),eq(93L),eq(1L))).thenReturn(CommonResult.success(new IotGuardDeviceApi.HubIdentity(93L,1L,null)));
        // U1 step-1 bind + U2 idempotent: guard_user_device keeps a single row
        // (2026-11-14 the view no longer carries hubDeviceId — iot_device.hub_device_id dropped)
        assertThat(service.bindDevice(1,100,"91").get("deviceId")).isEqualTo("91");
        service.bindDevice(1,100,"91");
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND member_id=100 AND device_id=91",Long.class)).isEqualTo(1);
        // U3 my-list is owner-scoped (admin subject "爸爸" stays invisible); duplicate name rejected (K5)
        assertThat(service.mySubjectList(1,100)).isEmpty();
        var created=service.createMySubject(1,100,"爷爷");
        assertThat(service.mySubjectList(1,100)).hasSize(1);
        assertThatThrownBy(()->service.createMySubject(1,100,"爷爷")).isInstanceOf(ServiceException.class);
        // U4 (2026-11-14 统一规则，以小程序为准)：普通设备 91 绑到无主控的新守护 → 409 引导；
        // 先绑中控 92（先绑定主控设备ID）：守护对象行写 hub、绑定行 hub=自身。
        assertThatThrownBy(()->service.bindSubjectDevice(1,100,91L,created.get("subjectId").toString()))
            .isInstanceOf(ServiceException.class).hasMessageContaining("先绑定主控");
        service.bindDevice(1,100,"92");
        assertThat(service.bindSubjectDevice(1,100,92L,created.get("subjectId").toString()).get("hubDeviceId")).isEqualTo(92L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE tenant_id=1 AND subject_id=?",Long.class,created.get("subjectId"))).isEqualTo(92L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=92",Long.class)).isEqualTo(92L);
        // 普通设备 91 随后绑定成功：绑定行复制守护对象行 hub（92）。
        var result=service.bindSubjectDevice(1,100,91L,created.get("subjectId").toString());
        assertThat(result.get("subjectName")).isEqualTo("爷爷");
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(92L);
        // U5 1v1 暂时约束：member 100 的第二个守护不能再占用中控 92（admin 改主控同受约束）。
        String second=service.createMySubject(1,100,"奶奶").get("subjectId").toString();
        assertThatThrownBy(()->repo.updateSubjectHub(1,second,92L))
            .isInstanceOf(ServiceException.class).hasMessageContaining("已绑定其他守护");
        // U6 (hub source = subject row)：admin 把 created 改到主控 83，既有绑定行级联。
        repo.updateSubjectHub(1,created.get("subjectId").toString(),83L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(83L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=92",Long.class)).isEqualTo(83L);
        assertThat(repo.jdbc.queryForObject("SELECT role FROM guard_subject_member WHERE tenant_id=1 AND subject_id=? AND member_id=100",String.class,created.get("subjectId"))).isEqualTo("OWNER");
        assertThat(repo.access(1,100,91L).get("name")).isEqualTo("爷爷");
        // U7 demo override (2026-11-09)：device 90 is pre-bound to the admin subject; the App step-2
        // binding overwrites the row to the requesting subject (last-write-wins) instead of the v1 409.
        service.bindDevice(1,100,"90");
        service.bindSubjectDevice(1,100,90L,created.get("subjectId").toString());
        assertThat(repo.jdbc.queryForObject("SELECT subject_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=90",String.class)).isEqualTo(created.get("subjectId").toString());
        // The flip is symmetric: another member binds the hub first, then takes device 90 back.
        service.bindDevice(1,101,"93");
        String takenBack=service.createMySubject(1,101,"爷爷").get("subjectId").toString();
        service.bindSubjectDevice(1,101,93L,takenBack);
        // The second member must also perform step-1 before rebinding device 90.
        service.bindDevice(1,101,"90");
        service.bindSubjectDevice(1,101,90L,takenBack);
        assertThat(repo.jdbc.queryForObject("SELECT subject_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=90",String.class)).isEqualTo(takenBack);
        // U8 ownership isolation: member 101 sees none of member 100's subjects and cannot use them
        repo.bindUserDevice(1,101,91L);
        assertThat(repo.mySubjects(1,101)).extracting(s->s.get("id")).doesNotContain(created.get("subjectId"));
        assertThatThrownBy(()->service.bindSubjectDevice(1,101,91L,created.get("subjectId").toString())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->repo.access(1,101,91L)).isInstanceOf(ServiceException.class);
    }
    @Test void appSelfServiceHubBindCoversTheFullFlow() {
        // 2026-11-17 App 自助绑主控（user rule：不强制、可后补；409 引导后走完完整流程）：
        // owner 校验 → SN 优先/纯数字兜底解析 → 写守护对象行 + 级联绑定行 → 1v1 保持。
        var snapshot91=new IotGuardDeviceSnapshot("91","床垫",3,1,"29",null,"SN91",true,Map.of(),Map.of(),null,null);
        var snapshot95=new IotGuardDeviceSnapshot("95","中控A",2,1,"77",null,"SN95",true,Map.of(),Map.of(),"GUARD_HUB",null);
        var snapshot96=new IotGuardDeviceSnapshot("96","中控B",2,1,"77",null,"SN96",true,Map.of(),Map.of(),"GUARD_HUB",null);
        var snapshot80=new IotGuardDeviceSnapshot("80","中控C",2,1,"77",null,"SN80",true,Map.of(),Map.of(),"GUARD_HUB",null);
        when(iot.snapshotsBySerial(anyString(),eq(List.of("91")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN95")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot95)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN96")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot96)));
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN80")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot80)));
        when(iot.snapshots(anyString(),eq(List.of(91L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        String owned=service.createMySubject(1,100,"爷爷").get("subjectId").toString();
        // F1 409 引导原样：普通设备先绑 → 守护对象无主控 → 409（App 就地展开主控输入框的前置）。
        service.bindDevice(1,100,"91");
        assertThatThrownBy(()->service.bindSubjectDevice(1,100,91L,owned))
            .isInstanceOf(ServiceException.class).hasMessageContaining("先绑定主控");
        // F2 非本人 403：owner 校验先于设备解析。
        assertThatThrownBy(()->service.bindMySubjectHub(1,200,owned,"SN96"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("不属于");
        // F3 SN 不存在（全局默认空桩 + 非纯数字不走平台 id 兜底）→ 404。
        assertThatThrownBy(()->service.bindMySubjectHub(1,100,owned,"NOPE"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("主控设备不存在");
        // F4 新绑定替换旧主控关联，原守护和设备保留。
        service.bindMySubjectHub(1,100,owned,"SN80");
        assertThat(repo.subjectHub(1,subject)).isNull();
        assertThat(repo.deviceHub(1,90)).isNull();
        assertThat(repo.subjectHub(1,owned)).isEqualTo(80L);
        // F5 完整流程：绑主控 SN96 → 重绑普通设备成功，绑定行复制 96（409 引导后的续走闭环）。
        var bound=service.bindMySubjectHub(1,100,owned,"SN96");
        assertThat(((Number)bound.get("hubDeviceId")).longValue()).isEqualTo(96L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE tenant_id=1 AND subject_id=?",Long.class,owned)).isEqualTo(96L);
        assertThat(service.bindSubjectDevice(1,100,91L,owned).get("hubDeviceId")).isEqualTo(96L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(96L);
        // F6 改绑级联：SN95 → 守护对象行与既有绑定行同步换 95。
        service.bindMySubjectHub(1,100,owned,"SN95");
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE tenant_id=1 AND subject_id=?",Long.class,owned)).isEqualTo(95L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(95L);
    }
    @Test void adminSearchDevicesForwardsContractBriefs() {
        // 2026-11-15 绑定弹窗模糊搜索：Guard 仅转发 IoT 契约（IOT-03 不直查 iot_device），字段照映射；
        // 空白/超长关键字直接返回空列表，不清求 IoT。
        assertThat(service.searchDevices(1,"  ")).isEmpty();
        assertThat(service.searchDevices(1,"x".repeat(65))).isEmpty();
        when(iot.searchDevices(anyString(),any(),eq(1L))).thenReturn(CommonResult.success(List.of(
            new IotGuardDeviceApi.DeviceBrief("90","睡测仪","SN90",3,null))));
        var result=service.searchDevices(1,"睡");
        assertThat(result).hasSize(1);
        assertThat(result.get(0).get("deviceId")).isEqualTo("90");
        assertThat(result.get(0).get("serialNo")).isEqualTo("SN90");
        verify(iot,times(1)).searchDevices(anyString(),argThat(q->"睡".equals(q.keyword()) && Integer.valueOf(20).equals(q.limit())),eq(1L));
    }
    @Test void updateHubValidatesDeviceAndCascadesToBoundRows() {
        var snapshot91=new IotGuardDeviceSnapshot("91","床垫",3,1,"29",null,"SN91",true,Map.of(),Map.of(),"SMART_SLEEP_MONITOR",null);
        when(iot.snapshots(anyString(),eq(List.of(91L)),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        when(iot.snapshots(anyString(),eq(List.of(77L)),eq(1L))).thenReturn(CommonResult.success(List.of()));
        // create with hub 91, admin-assign copies the subject hub into the bound row
        String sid=service.createMemberSubject(1,100,91L,"爷爷");
        // 2026-11-15 手输编号对齐小程序：SN 直连（snapshotsBySerial 命中）与纯数字平台 id 兜底
        // （全局默认桩返回空 -> snapshots(List.of(91L))）双路径都覆盖；绑定/认领仍幂等。
        when(iot.snapshotsBySerial(anyString(),eq(List.of("SN91")),eq(1L))).thenReturn(CommonResult.success(List.of(snapshot91)));
        service.assign(1,"SN91",sid);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE subject_id=?",Long.class,sid)).isEqualTo(91L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(91L);
        // 2026-11-15 admin assign 对齐小程序 step-1：认领行幂等写入守护 owner（100）名下（否则 App
        // 换绑会被 403「请先添加该设备」拦住）；重复 assign 不新增行，与 App bindDevice 幂等语义一致。
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND member_id=100 AND device_id=91",Long.class)).isEqualTo(1L);
        service.assign(1,"91",sid);
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND member_id=100 AND device_id=91",Long.class)).isEqualTo(1L);
        // hub change cascades to the bound row; a missing device is rejected; null clears
        service.updateSubjectHub(1,sid,90L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE subject_id=?",Long.class,sid)).isEqualTo(90L);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=1 AND device_id=91",Long.class)).isEqualTo(90L);
        assertThatThrownBy(()->service.updateSubjectHub(1,sid,77L)).isInstanceOf(ServiceException.class);
        service.updateSubjectHub(1,sid,null);
        assertThat(repo.jdbc.queryForObject("SELECT hub_device_id FROM guard_device_subject WHERE subject_id=?",Long.class,sid)).isNull();
    }
    @Test void unassignBlocksActiveSessionAndDeletesOnlySubjectDeviceRow() {
        // wrong subject is rejected with 409 (device 90 is bound to the setup subject)
        assertThatThrownBy(()->service.unassign(1,90,"0123456789abcdef0123456789abcdef"))
            .isInstanceOf(ServiceException.class).hasMessageContaining("其他守护");
        // no session -> unbind deletes the subject-device row only
        service.unassign(1,90,subject);
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_subject_device WHERE tenant_id=1 AND device_id=90",Long.class)).isEqualTo(0L);
        // rebind and start a session -> unbind is blocked while the session is ACTIVE
        // setup subject is ownerless (repo.createSubject): the step-1 claim is skipped, binding unaffected
        // （"90" 纯数字：SN 未命中 -> 平台 id 兑底路径）
        service.assign(1,"90",subject);
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=1 AND device_id=90",Long.class)).isEqualTo(0L);
        service.start(1,100,90,"unbind-block");
        assertThatThrownBy(()->service.unassign(1,90,subject))
            .isInstanceOf(ServiceException.class).hasMessageContaining("进行中");
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"monitoring","unknown","starting","stopping"})
    void automaticStartStopsOrphanIotTaskThenStartsNewReportOnce(String busyState) {
        var busy=new IotGuardDeviceSnapshot("90","坐垫",3,1,"29",null,"SN90",true,Map.of(),Map.of("status",busyState,"reportId","G-old-iot"),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(busy)));
        var started=service.start(1,100,90,"auto-orphan");
        assertThat(started.get("startStatus")).isEqualTo("STARTED");
        assertThat(started.get("reportId")).isNotEqualTo("G-old-iot");
        assertThat(service.start(1,100,90,"auto-orphan").get("sessionId")).isEqualTo(started.get("sessionId"));
        var order=inOrder(iot);
        order.verify(iot).command(anyString(),argThat(cmd->"stop".equals(cmd.action()) && "G-old-iot".equals(cmd.reportId())),eq(1L));
        order.verify(iot).command(anyString(),argThat(cmd->"start".equals(cmd.action()) && started.get("reportId").equals(cmd.reportId())),eq(1L));
        verify(iot,times(2)).command(anyString(),any(),eq(1L));
    }
    @Test void automaticStartStopsOwnPersistedSessionAndReleasesActiveSlot() {
        var old=service.start(1,100,90,"old-auto");
        String oldId=old.get("sessionId").toString(),report=old.get("reportId").toString();
        // Recover a legacy STARTING row left behind before business-id mapping was corrected.
        repo.jdbc.update("UPDATE guard_quick_check_session SET start_status='STARTING' WHERE tenant_id=1 AND session_id=?",oldId);
        var busy=new IotGuardDeviceSnapshot("90","坐垫",3,1,"29",null,"SN90",true,Map.of(),Map.of("status","unknown","reportId",report),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(busy)));
        var started=service.start(1,100,90,"new-auto");
        assertThat(started.get("startStatus")).isEqualTo("STARTED");
        assertThat(repo.session(1,oldId)).containsEntry("lifecycle_status","STOPPED").containsEntry("active_device_id",null);
        assertThat(started.get("reportId")).isNotEqualTo(report);
        verify(iot).command(anyString(),argThat(cmd->"stop".equals(cmd.action()) && report.equals(cmd.reportId())),eq(1L));
    }
    @Test void automaticStartDoesNotProceedWhenStopIsUnconfirmedOrReportMissing() {
        var busy=new IotGuardDeviceSnapshot("90","坐垫",3,1,"29",null,"SN90",true,Map.of(),Map.of("status","monitoring","reportId","G-old-iot"),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(busy)));
        when(iot.command(anyString(),argThat(cmd->cmd!=null && "stop".equals(cmd.action())),eq(1L)))
            .thenReturn(CommonResult.success(Map.of("status","unknown")));
        assertThatThrownBy(()->service.start(1,100,90,"failed-auto")).hasMessageContaining("原监测未确认结束");
        assertThat(repo.previousRequest(1,100,90,"failed-auto")).isNull();
        var missing=new IotGuardDeviceSnapshot("90","坐垫",3,1,"29",null,"SN90",true,Map.of(),Map.of("status","unknown"),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(missing)));
        assertThatThrownBy(()->service.start(1,100,90,"missing-auto")).hasMessageContaining("缺少有效报告号");
        verify(iot,times(1)).command(anyString(),any(),eq(1L));
    }
    @Test void automaticStartRetainsOtherMembersSessionOwnership() {
        var old=service.start(1,100,90,"other-auto");repo.grant(1,subject,101,true);
        var busy=new IotGuardDeviceSnapshot("90","坐垫",3,1,"29",null,"SN90",true,Map.of(),Map.of("status","monitoring","reportId",old.get("reportId").toString()),"HEALTH_ASSESSMENT_PAD",null);
        when(iot.snapshots(anyString(),eq(List.of(90L)),eq(1L))).thenReturn(CommonResult.success(List.of(busy)));
        assertThatThrownBy(()->service.start(1,101,90,"other-auto-new")).isInstanceOf(ServiceException.class);
        verify(iot,times(1)).command(anyString(),any(),eq(1L));
    }
    @Test void restartStopsExactOldReportThenStartsOnce() {
        var old=service.start(1,100,90,"old-start");
        String oldId=old.get("sessionId").toString();
        String oldReport=old.get("reportId").toString();
        repo.startResult(1,oldId,false,null);
        var replacement=service.start(1,100,90,"restart",oldId);
        var repeated=service.start(1,100,90,"restart",oldId);
        assertThat(repeated.get("sessionId")).isEqualTo(replacement.get("sessionId"));
        assertThat(replacement.get("reportId")).isNotEqualTo(oldReport);
        assertThat(service.status(1,100,oldId).get("lifecycleStatus")).isEqualTo("STOPPED");
        var order=inOrder(iot);
        order.verify(iot).command(anyString(),argThat(cmd->"stop".equals(cmd.action()) && oldReport.equals(cmd.reportId())),eq(1L));
        order.verify(iot).command(anyString(),argThat(cmd->"start".equals(cmd.action()) && replacement.get("reportId").equals(cmd.reportId())),eq(1L));
        verify(iot,times(3)).command(anyString(),any(),eq(1L));
    }
    @Test void supplierStartFailureSurfacesInSessionView() {
        // 2026-11-18 三方错误透传（user rule：点开始快检即可看到三方真实报错）：IoT 侧 start 命令抛
        // ServiceException（IoT 已脱敏的供应商错误）→ 会话 last_error 存真实原因、START_UNKNOWN 不变、
        // 不自动重试；status 轮询同样可见（小程序 stateDescription 直接展示 lastError）。
        when(iot.command(anyString(),argThat(cmd->cmd!=null && "start".equals(cmd.action())),eq(1L)))
            .thenThrow(new ServiceException(500,"供应商命令未确认成功(供应商 HTTP 状态 500)。报告号已保留，请先停止本轮监测再重试。"));
        var view=service.start(1,100,90,"supplier-fail");
        assertThat(view.get("startStatus")).isEqualTo("START_UNKNOWN");
        assertThat(String.valueOf(view.get("lastError"))).contains("供应商 HTTP 状态 500");
        assertThat(String.valueOf(service.status(1,100,view.get("sessionId").toString()).get("lastError")))
            .contains("供应商 HTTP 状态 500");
    }
    @Test void unconfirmedStopPreventsReplacementStart() {
        var old=service.start(1,100,90,"old-uncertain");
        String oldId=old.get("sessionId").toString();
        when(iot.command(anyString(),argThat(cmd->cmd!=null && "stop".equals(cmd.action())),eq(1L)))
            .thenReturn(CommonResult.success(Map.of("status","unknown")));
        assertThatThrownBy(()->service.start(1,100,90,"restart-uncertain",oldId))
            .isInstanceOf(ServiceException.class).hasMessageContaining("旧监测未确认结束");
        assertThat(repo.session(1,oldId).get("active_device_id")).isNotNull();
        verify(iot,times(1)).command(anyString(),argThat(cmd->"start".equals(cmd.action())),eq(1L));
    }
    @Test void restartCannotStopAnotherMembersSession() {
        var old=service.start(1,100,90,"other-owner");
        repo.grant(1,subject,101,true,"OWNER");
        assertThatThrownBy(()->service.start(1,101,90,"restart-other",old.get("sessionId").toString()))
            .isInstanceOf(ServiceException.class);
        verify(iot,times(1)).command(anyString(),any(),eq(1L));
    }
    @Test void noNoticeDoesNotQueryAndOldOrWrongDeviceNoticeCannotCompleteNewSession() throws Exception {
        var started=service.start(1,100,90,"no-notice");String report=started.get("reportId").toString();
        worker.runOnce();inbox.save("wrong","NOTICE","OTHER",report,"{}");worker.runOnce();
        inbox.save("old","NOTICE","SN90","OLD-REPORT","{}");worker.runOnce();
        verifyNoInteractions(reports);
        assertThat(service.report(1,100,started.get("sessionId").toString()).get("reportData")).isNull();
        assertThat(service.history(1,100,90,1,20,true)).isEmpty();
    }
    @Test void noticeBeforeStartResponseSurvivesAndReportUsesSamePairAndPersists() throws Exception {
        var row=repo.reserve(1,100,90,subject,"SN90","race");String id=row.get("id").toString(),report=row.get("report_id").toString();
        var raw=json.readTree("{\"code\":200,\"flag\":true,\"data\":{\"reportId\":\""+report+"\",\"heart_rate\":72}}");
        when(reports.query(1L,"SN90",report)).thenReturn(raw);
        inbox.save("notice","NOTICE","SN90",report,"{}");worker.runOnce();
        repo.startResult(1,id,true,null);worker.runOnce();
        var result=service.report(1,100,id);
        assertThat(result.get("reportStatus")).isEqualTo("REPORT_READY");assertThat(result.get("reportData")).isNotNull();
        verify(reports,times(1)).query(1L,"SN90",report);
        assertThat(repo.jdbc.queryForObject("SELECT COUNT(*) FROM guard_quick_check_report",Long.class)).isEqualTo(1);
        assertThat(service.history(1,100,90,1,20,true)).singleElement()
            .satisfies(item -> assertThat(item.get("sessionId")).isEqualTo(id));
        assertThat(repo.session(1,id).get("active_device_id")).isNull();
    }
    @Test void completedQuickResultWithoutNoticeFetchesAndReleasesOnlyItsSession() throws Exception {
        var started=service.start(1,100,90,"result-only");
        String id=started.get("sessionId").toString(),report=started.get("reportId").toString();
        String completed="{\"reportType\":\"QUICK\",\"status\":\"COMPLETED\"}";
        inbox.save("other-device","RESULT","SN91",report,completed);
        inbox.save("other-report","RESULT","SN90","OLD-REPORT",completed);
        inbox.save("failed","RESULT","SN90",report,"{\"reportType\":\"QUICK\",\"status\":\"FAILED\"}");
        inbox.save("sleep","RESULT","SN90",report,"{\"reportType\":\"SLEEP\",\"status\":\"COMPLETED\"}");
        worker.runOnce();
        verifyNoInteractions(reports);
        assertThat(repo.session(1,id).get("active_device_id")).isNotNull();

        when(reports.query(1L,"SN90",report)).thenReturn(json.readTree(
            "{\"code\":200,\"flag\":true,\"data\":{\"reportId\":\""+report+"\",\"average_heart_rate\":72}}"));
        inbox.save("quick-completed","RESULT","SN90",report,completed);
        worker.runOnce();
        inbox.save("late-notice","NOTICE","SN90",report,"{}");
        worker.runOnce();
        verify(reports,times(1)).query(1L,"SN90",report);
        assertThat(service.report(1,100,id).get("reportStatus")).isEqualTo("REPORT_READY");
        assertThat(repo.session(1,id).get("active_device_id")).isNull();
    }
    @Test void historyAndReportExposeCallbackReportUrlWithLatestResultWinning() {
        var started=service.start(1,100,90,"report-url");String id=started.get("sessionId").toString(),report=started.get("reportId").toString();
        // No RESULT callback yet: both views carry no link.
        assertThat(service.history(1,100,90,1,20).get(0).get("reportUrl")).isNull();
        assertThat(service.report(1,100,id).get("reportUrl")).isNull();
        // COMPLETED result -> H5 link exposed on the history row and the report view.
        String url="http://healthtest.woosleep.cn/web/quickCheckReport?reportId="+report;
        inbox.save("result-1","RESULT","SN90",report,"{\"serialNo\":\"SN90\",\"reportId\":\""+report+"\",\"reportType\":\"SLEEP\",\"reportUrl\":\""+url+"\",\"timestamp\":1,\"status\":\"COMPLETED\"}");
        assertThat(service.history(1,100,90,1,20).get(0).get("reportUrl")).isEqualTo(url);
        assertThat(service.report(1,100,id).get("reportUrl")).isEqualTo(url);
        // Re-delivery with a changed status is a NEW inbox row (id larger): the newest FAILED row wins and clears the link.
        inbox.save("result-2","RESULT","SN90",report,"{\"serialNo\":\"SN90\",\"reportId\":\""+report+"\",\"reportType\":\"SLEEP\",\"reportUrl\":\"\",\"timestamp\":2,\"status\":\"FAILED\"}");
        assertThat(service.history(1,100,90,1,20).get(0).get("reportUrl")).isNull();
        assertThat(service.report(1,100,id).get("reportUrl")).isNull();
    }
    @Test void failedSupplierResponseIsNotAReportAndRetryDoesNotStartAgain() throws Exception {
        var started=service.start(1,100,90,"provider-fail");String id=started.get("sessionId").toString(),report=started.get("reportId").toString();
        when(reports.query(anyLong(),anyString(),anyString())).thenReturn(json.readTree("{\"code\":403,\"flag\":false,\"data\":{\"value\":72}}"));
        inbox.save("notice","NOTICE","SN90",report,"{}");worker.runOnce();
        assertThat(service.status(1,100,id).get("reportStatus")).isEqualTo("FETCH_RETRY");
        assertThat(repo.report(1,id)).isEmpty();verify(iot,times(1)).command(anyString(),any(),eq(1L));
    }
    @Test void concurrentReservationsOnlyCreateOnePhysicalSlot() throws Exception {
        var pool=Executors.newFixedThreadPool(4);
        try {
            var tasks=new ArrayList<Callable<Boolean>>();
            for(int i=0;i<4;i++){final int n=i;tasks.add(()->{try{repo.reserve(1,100,90,subject,"SN90","parallel-"+n);return true;}catch(ServiceException ex){return false;}});}
            int success=0;for(var future:pool.invokeAll(tasks)) if(future.get()) success++;
            assertThat(success).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }
    @Test void validatesReportIdentityAndNormalizesOnlyExactTestHost() throws Exception {
        var raw=json.readTree("{\"code\":200,\"flag\":true,\"data\":{\"report_id\":\"R1\",\"reportUrl\":\"https://healthtest.woosleep.cn/web/x\",\"other\":\"https://other.test/x\"}}");
        var data=GuardQuickCheckWorker.validatedData(raw,"SN90","R1");
        assertThat(data.path("reportUrl").asText()).startsWith("http://healthtest.woosleep.cn/");
        assertThat(data.path("other").asText()).startsWith("https://");
        assertThat(raw.path("data").path("reportUrl").asText()).startsWith("https://");
        assertThatThrownBy(()->GuardQuickCheckWorker.validatedData(raw,"SN90","R2")).isInstanceOf(IllegalStateException.class);
    }
    @Test void realtimeOnlyPushesSubscribedDeviceAndRevocationClosesSocket() throws Exception {
        var redis=mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),anyList()))
            .thenReturn("{\"tenant\":1,\"member\":100,\"devices\":[90]}");
        var socket=new GuardRealtimeSocket(repo,redis);
        var raw=mock(org.springframework.web.socket.WebSocketSession.class);
        when(raw.getId()).thenReturn("socket1");when(raw.isOpen()).thenReturn(true);
        try {
            socket.refreshAccess();socket.afterConnectionEstablished(raw);
            ReflectionTestUtils.invokeMethod(socket,"push","{\"tenantId\":1,\"deviceId\":\"90\",\"message\":{\"payload\":{\"heartRate\":72}}}");
            verify(raw,never()).sendMessage(any());
            socket.handleMessage(raw,new org.springframework.web.socket.TextMessage("{\"type\":\"subscribe\",\"ticket\":\""+"a".repeat(72)+"\"}"));
            clearInvocations(raw);
            ReflectionTestUtils.invokeMethod(socket,"push","{\"tenantId\":2,\"deviceId\":\"90\"}");
            ReflectionTestUtils.invokeMethod(socket,"push","{\"tenantId\":1,\"deviceId\":\"91\"}");
            verify(raw,never()).sendMessage(any());
            ReflectionTestUtils.invokeMethod(socket,"push","{\"tenantId\":1,\"deviceId\":\"90\",\"message\":{\"payload\":{\"heartRate\":72}}}");
            verify(raw).sendMessage(argThat(frame->frame.getPayload().toString().contains("heartRate")));
            repo.grant(1,subject,100,false);socket.refreshAccess();
            verify(raw).close(org.springframework.web.socket.CloseStatus.POLICY_VIOLATION);
        } finally {socket.stop();}
    }
    @Test void forgedOrUnauthorizedRealtimeTicketDoesNotSubscribe() throws Exception {
        var redis=mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),anyList()))
            .thenReturn("{\"tenant\":1,\"member\":101,\"devices\":[90]}");
        var socket=new GuardRealtimeSocket(repo,redis);var raw=mock(org.springframework.web.socket.WebSocketSession.class);
        when(raw.getId()).thenReturn("denied");when(raw.isOpen()).thenReturn(true);
        try{socket.refreshAccess();socket.afterConnectionEstablished(raw);socket.handleMessage(raw,new org.springframework.web.socket.TextMessage("{\"type\":\"subscribe\",\"ticket\":\""+"a".repeat(72)+"\"}"));
            verify(raw).close(org.springframework.web.socket.CloseStatus.POLICY_VIOLATION);verify(raw,never()).sendMessage(any());
        }finally{socket.stop();}
    }
}

