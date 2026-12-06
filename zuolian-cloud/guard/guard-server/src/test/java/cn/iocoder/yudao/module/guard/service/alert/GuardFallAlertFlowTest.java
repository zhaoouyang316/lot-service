package cn.iocoder.yudao.module.guard.service.alert;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.guard.service.device.GuardDeviceRepository;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** H2 + direct consume() tests for the fall alert chain. Never subscribes a real Redis bus. */
class GuardFallAlertFlowTest {
    GuardFallAlertRepository repo;GuardDeviceRepository deviceRepo;GuardFallAlertConsumer consumer;GuardFallAlertService service;
    String subject;
    @BeforeEach void setup() throws Exception {
        var source=new DriverManagerDataSource("jdbc:h2:mem:guardFall"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        repo=new GuardFallAlertRepository(source);deviceRepo=new GuardDeviceRepository(source);
        for(String file:List.of("20261104_guard_device_app.sql","guard_callback_inbox.sql","20261114_guard_fall_alert.sql")) {
            String ddl=Files.readString(Path.of("../sql/mysql",file)).replaceAll("(?m)^--.*$","")
                .replaceAll("CHARACTER SET ascii COLLATE ascii_bin","")
                .replaceAll("(?i)ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","")
                .replaceAll("\\bJSON\\b","LONGTEXT");
            for(String sql:ddl.split(";"))
                if(!sql.isBlank() && !sql.trim().matches("(?i)(SET @|PREPARE |EXECUTE |DEALLOCATE ).*")) repo.jdbc.execute(sql);
        }
        repo.jdbc.execute("ALTER TABLE guard_device_subject ADD COLUMN IF NOT EXISTS hub_device_id BIGINT NULL");
        // 20261124_guard_fall_alert_types.sql 增量列（H2 直排，PREPARE/EXECUTE 剥离无法复用原文件）
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS alert_type VARCHAR(16) NOT NULL DEFAULT 'FALL'");
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS handle_status VARCHAR(16) NOT NULL DEFAULT 'UNHANDLED'");
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS handler_type VARCHAR(8) NULL");
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS handler_id VARCHAR(64) NULL");
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS handle_time TIMESTAMP NULL");
        repo.jdbc.execute("ALTER TABLE guard_fall_alert ADD COLUMN IF NOT EXISTS handle_remark VARCHAR(256) NULL");
        consumer=new GuardFallAlertConsumer(repo,mock(StringRedisTemplate.class));
        service=new GuardFallAlertService();ReflectionTestUtils.setField(service,"repo",repo);
        subject=deviceRepo.createSubject(1,"爸爸");
        // 2026-11-17 hub 1v1 规则后 assign 普通设备需 subject 先有主控（存量红测试修复）：
        // 先绑 89 号设备为主控（hubOverride=89），再绑告警测试设备 90。
        deviceRepo.assign(1,89,subject,89L);
        deviceRepo.assign(1,90,subject,null);
        deviceRepo.grant(1,subject,100,true);deviceRepo.grant(1,subject,101,true);
    }
    private String alarm(String eventId,long device,int fallStatus,String type) {
        return alarm(eventId,device,fallStatus,type,"FALL");
    }
    private String alarm(String eventId,long device,int fallStatus,String type,String alertType) {
        var message=new LinkedHashMap<String,Object>();
        message.put("type",type);message.put("alertType",alertType);message.put("fallStatus",fallStatus);
        message.put("someoneExists",1);message.put("heartBeat",1);
        message.put("motionStatus",0);message.put("movementSigns",50);message.put("receivedTime",System.currentTimeMillis());
        var event=new LinkedHashMap<String,Object>();
        event.put("tenantId",1L);event.put("connectionId",0);event.put("deviceId",String.valueOf(device));
        event.put("productId","88");event.put("supplierDeviceId","860000000000001");
        event.put("receivedAt",System.currentTimeMillis());event.put("messageId",eventId);event.put("message",message);
        return JsonUtils.toJsonString(event);
    }
    private String firstId(long member) { return repo.alertPage(1,member,1,20).get(0).get("alert_id").toString(); }
    @Test void alarmExpandsToEnabledMembersAndPersistsOneRowPerRecipient() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        assertThat(repo.alertCount(1,100)).isEqualTo(1);
        assertThat(repo.alertCount(1,101)).isEqualTo(1);
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(2);
        var row=repo.alertPage(1,100,1,20).get(0);
        assertThat(row.get("imei")).isEqualTo("860000000000001");
        assertThat(row.get("fall_status")).isEqualTo(1);
        assertThat(row.get("notify_status")).isEqualTo("WAITING");
    }
    @Test void redeliveredEventConvergesWithoutDuplicate() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        consumer.consume(alarm("e1",90,1,"alarm"));
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(2);
    }
    @Test void nonAlarmOrNoFallIsIgnored() {
        consumer.consume(alarm("s1",90,1,"signs"));
        consumer.consume(alarm("a0",90,0,"alarm"));
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(0);
    }
    @Test void markReadIsOwnerScopedAndIdempotent() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        String id=firstId(100);
        assertThat(service.markRead(1,100,id)).isTrue();
        assertThat(service.markRead(1,100,id)).isFalse();
        assertThat(service.markRead(1,101,id)).isFalse();
        assertThat(repo.alert(1,100,id).get("read_status")).isEqualTo(1);
    }
    @Test void alertOwnershipIsEnforced() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        String id=firstId(100);
        assertThat(service.alert(1,100,id)).containsKey("alarm");
        assertThatThrownBy(()->service.alert(1,101,id)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->service.alert(2,100,id)).isInstanceOf(ServiceException.class);
    }
    @Test void unboundDeviceHasNoRecipients() {
        consumer.consume(alarm("e2",91,1,"alarm"));
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(0);
    }
    @Test void disabledMemberIsExcluded() {
        deviceRepo.grant(1,subject,101,false);
        consumer.consume(alarm("e3",90,1,"alarm"));
        assertThat(repo.alertCount(1,100)).isEqualTo(1);
        assertThat(repo.alertCount(1,101)).isEqualTo(0);
    }
    @Test void adminPageFiltersByDeviceAndMember() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        assertThat(service.adminAlerts(1,1,20,90L,null,null,null)).containsEntry("total",2L);
        assertThat(service.adminAlerts(1,1,20,90L,100L,null,null)).containsEntry("total",1L);
        assertThat(service.adminAlerts(1,1,20,91L,null,null,null)).containsEntry("total",0L);
    }
    @Test void appPageIsMemberScoped() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        assertThat(service.alerts(1,100,1,20)).containsEntry("total",1L);
        assertThat(service.alerts(1,101,1,20)).containsEntry("total",1L);
    }
    @Test void malformedEventDoesNotStopConsumer() {
        assertThatCode(()->consumer.consume("not-json")).doesNotThrowAnyException();
        assertThatCode(()->consumer.consume("{}")).doesNotThrowAnyException();
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(0);
    }
    @Test void alarmSnapshotIsParsedIntoView() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        var view=service.alert(1,100,firstId(100));
        assertThat(view.get("alarm")).isInstanceOf(Map.class);
        assertThat(((Map<?,?>)view.get("alarm")).get("fallStatus")).isEqualTo(1);
        assertThat(view.get("deviceId")).isEqualTo("90");
    }

    // ---------- 2026-11-24 三源泛化（跌倒/呼救 0→1、心跳 1→0）+ 人工处理 ----------

    @Test void helpAlarmPersistsWithAlertType() {
        consumer.consume(alarm("h1",90,0,"alarm","HELP"));
        var view=service.alert(1,100,firstId(100));
        assertThat(view.get("alertType")).isEqualTo("HELP");
        assertThat(view.get("fallStatus")).isEqualTo(0);
        assertThat(((Map<?,?>)view.get("alarm")).get("alertType")).isEqualTo("HELP");
    }
    @Test void heartbeatAlarmPersistsWithAlertType() {
        // 心跳 1→0 跳变：fallStatus=0 非 FALL 触发源，靠 alertType=HEARTBEAT 放行
        consumer.consume(alarm("hb1",90,0,"alarm","HEARTBEAT"));
        var view=service.alert(1,100,firstId(100));
        assertThat(view.get("alertType")).isEqualTo("HEARTBEAT");
    }
    @Test void unknownAlertTypeIsIgnored() {
        consumer.consume(alarm("x1",90,1,"alarm","RESIDENT"));
        assertThat(repo.adminCount(1,null,null,null,null)).isEqualTo(0);
    }
    @Test void legacyAlarmWithoutTypeFallsBackToFall() {
        // 旧帧无 alertType：按 fallStatus=1 兜底 FALL
        var json=alarm("legacy",90,1,"alarm").replace("\"alertType\":\"FALL\",","");
        consumer.consume(json);
        var view=service.alert(1,100,firstId(100));
        assertThat(view.get("alertType")).isEqualTo("FALL");
    }
    @Test void adminFiltersByAlertTypeAndHandleStatus() {
        consumer.consume(alarm("e1",90,1,"alarm","FALL"));
        consumer.consume(alarm("h1",90,0,"alarm","HELP"));
        assertThat(service.adminAlerts(1,1,20,null,null,"HELP",null)).containsEntry("total",2L);
        assertThat(service.adminAlerts(1,1,20,null,null,"FALL",null)).containsEntry("total",2L);
        assertThat(service.adminAlerts(1,1,20,null,null,null,"UNHANDLED")).containsEntry("total",4L);
    }
    @Test void handleMarksConfirmedOrFalseAlarmAndIsOverwritable() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        String id=firstId(100);
        var handled=service.handleAlert(1,id,"CONFIRMED","1","已电话确认");
        assertThat(handled.get("handleStatus")).isEqualTo("CONFIRMED");
        assertThat(handled.get("handlerId")).isEqualTo("1");
        assertThat(handled.get("handleRemark")).isEqualTo("已电话确认");
        // 重复处理覆盖更新（误报改判）；每接收人一行 alert_id 独立，101 的行独立处理
        var revised=service.handleAlert(1,id,"FALSE_ALARM","1","复核为误报");
        assertThat(revised.get("handleStatus")).isEqualTo("FALSE_ALARM");
        assertThat(service.alert(1,100,id).get("handleStatus")).isEqualTo("FALSE_ALARM");
        var row101=service.handleAlert(1,firstId(101),"CONFIRMED","1",null);
        assertThat(row101.get("handleStatus")).isEqualTo("CONFIRMED");
    }
    @Test void handleValidatesStatusAndHandler() {
        consumer.consume(alarm("e1",90,1,"alarm"));
        String id=firstId(100);
        assertThatThrownBy(()->service.handleAlert(1,id,"BAD","1",null)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->service.handleAlert(1,id,"CONFIRMED","",null)).isInstanceOf(ServiceException.class);
    }
    @Test void handleMissingAlertThrows404() {
        assertThatThrownBy(()->service.handleAlert(1,"0123456789abcdef0123456789abcdef","CONFIRMED","1",null))
                .isInstanceOf(ServiceException.class);
    }
}
