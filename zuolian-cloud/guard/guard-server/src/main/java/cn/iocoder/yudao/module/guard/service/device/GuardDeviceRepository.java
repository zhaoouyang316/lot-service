package cn.iocoder.yudao.module.guard.service.device;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;

/** [IOT-DEPLOY] Guard tables only. Explicit tenant predicates on JDBC (no MyBatis interceptor).
 * Session row is the durable fetch job; leased compare-and-set supports MySQL5.7/multiple instances.
 * Physical command is outside the transaction; UNKNOWN keeps the device slot until reconciliation.
 * 2026-11-14 table-spec (sql/mysql/20261114_guard_table_spec.sql): guard_device_subject.id renamed to
 * subject_id and guard_quick_check_session.id to session_id (auto-increment id took over the PK);
 * SELECT lists keep the legacy Map key "id" via AS aliases so Service/Controller/App stay unchanged. */
public class GuardDeviceRepository {
    final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    public GuardDeviceRepository(DataSource source) {
        jdbc=new JdbcTemplate(source); tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    }
    static Timestamp now() { return Timestamp.from(Instant.ofEpochMilli(System.currentTimeMillis())); }
    static String id() { return UUID.randomUUID().toString().replace("-",""); }
    static ServiceException error(int code,String text) { return new ServiceException(code,text); }
    public Map<String,Object> access(long tenant,long member,long device) {
        var list=jdbc.queryForList("SELECT d.subject_id,s.name FROM guard_subject_device d JOIN guard_device_subject s ON s.subject_id=d.subject_id AND s.tenant_id=d.tenant_id JOIN guard_subject_member m ON m.tenant_id=d.tenant_id AND m.subject_id=d.subject_id WHERE d.tenant_id=? AND d.device_id=? AND m.member_id=? AND m.enabled=1",tenant,device,member);
        if(list.isEmpty()) throw error(403,"设备未授权或授权已撤销");
        return list.get(0);
    }
    public List<Map<String,Object>> devicePage(long tenant,long member,int page,int size) {
        return jdbc.queryForList("SELECT d.device_id,d.subject_id,s.name AS subject_name FROM guard_subject_device d JOIN guard_device_subject s ON s.subject_id=d.subject_id AND s.tenant_id=d.tenant_id JOIN guard_subject_member m ON m.tenant_id=d.tenant_id AND m.subject_id=d.subject_id WHERE d.tenant_id=? AND m.member_id=? AND m.enabled=1 ORDER BY d.device_id DESC LIMIT ? OFFSET ?",tenant,member,size,(page-1)*size);
    }
    public long deviceCount(long tenant,long member) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM guard_subject_device d JOIN guard_subject_member m ON m.tenant_id=d.tenant_id AND m.subject_id=d.subject_id WHERE d.tenant_id=? AND m.member_id=? AND m.enabled=1",Long.class,tenant,member);
    }
    /** [IOT-DEPLOY] Normalize the legacy business-id map key explicitly. The table also has
     * an auto-increment id; SELECT s.*, session_id AS id creates duplicate column labels and
     * driver-dependent results. All session readers use this mapping in either deployment mode. */
    List<Map<String,Object>> querySessionRows(String sql,Object... args) {
        var rows=jdbc.queryForList(sql,args);
        for(var row:rows) row.put("id",row.get("session_id"));
        return rows;
    }
    public Map<String,Object> session(long tenant,String id) {
        var rows=querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.session_id=?",tenant,id);
        if(rows.isEmpty()) throw error(404,"检测记录不存在"); return rows.get(0);
    }
    public Map<String,Object> owned(long tenant,long member,String id) {
        var row=session(tenant,id);
        if(((Number)row.get("member_id")).longValue()!=member) throw error(403,"仅本次检测发起人可查看报告");
        var current=access(tenant,member,((Number)row.get("device_id")).longValue());
        if(!Objects.equals(current.get("subject_id"),row.get("subject_id"))) throw error(403,"设备已换绑，旧报告不继承");
        return row;
    }
    public List<Map<String,Object>> history(long tenant,long member,long device,int page,int size,boolean reportOnly) {
        var grant=access(tenant,member,device);
        String reportFilter = reportOnly
                ? " AND s.report_status='REPORT_READY' AND EXISTS (SELECT 1 FROM guard_quick_check_report r WHERE r.tenant_id=s.tenant_id AND r.session_id=s.session_id)"
                : "";
        return querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.member_id=? AND s.device_id=? AND s.subject_id=?"
                + reportFilter + " ORDER BY s.create_time DESC,s.session_id DESC LIMIT ? OFFSET ?",tenant,member,device,grant.get("subject_id"),size,(page-1)*size);
    }
    public Map<String,Object> reserve(long tenant,long member,long device,String subject,String serial,String request) {
        try {
            return tx.execute(status->{
                var old=querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.member_id=? AND s.request_id=?",tenant,member,request);
                if(!old.isEmpty()) {
                    var row=old.get(0);
                    if(((Number)row.get("device_id")).longValue()!=device) throw error(409,"同一请求标识不能用于不同设备");
                    row.put("new_session",false);return row;
                }
                String id=id(),report="G"+id().substring(0,30);Timestamp time=now();
                jdbc.update("INSERT INTO guard_quick_check_session (session_id,tenant_id,member_id,device_id,subject_id,serial_no,report_id,request_id,start_status,report_status,lifecycle_status,active_device_id,create_time,update_time) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    id,tenant,member,device,subject,serial,report,request,"STARTING","WAITING_NOTICE","ACTIVE",device,time,time);
                action(tenant,id,"START_REQUESTED",null);
                var row=session(tenant,id);row.put("new_session",true);return row;
            });
        } catch(DuplicateKeyException duplicate) {
            var old=querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.member_id=? AND s.request_id=?",tenant,member,request);
            if(!old.isEmpty() && ((Number)old.get(0).get("device_id")).longValue()==device) {old.get(0).put("new_session",false);return old.get(0);}
            throw error(409,"该设备已有检测任务或命令待确认，请勿重复启动");
        }
    }
    /** [IOT-DEPLOY] Read the durable active device slot before automatic exact-report stop.
     * Caller must enforce member/subject ownership; never returns this internal row to the App. */
    public Map<String,Object> activeDeviceSession(long tenant,long device) {
        var rows=querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.active_device_id=?",tenant,device);
        return rows.isEmpty()?null:rows.get(0);
    }
    public Map<String,Object> previousRequest(long tenant,long member,long device,String request) {
        var rows=querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.member_id=? AND s.request_id=?",tenant,member,request);
        if(rows.isEmpty()) return null;
        if(((Number)rows.get(0).get("device_id")).longValue()!=device) throw error(409,"同一请求标识不能用于不同设备");
        return rows.get(0);
    }
    /** [IOT-DEPLOY] 2026-11-18 start 失败原因透传（user rule：三方错误要报给小程序）：error 为 IoT 侧
     * 已脱敏的上游消息（供应商拒绝/网络异常类别），空则回退固定文案；UNKNOWN 语义不变（不自动重试）。 */
    public void startResult(long tenant,String id,boolean success,String error) {
        tx.executeWithoutResult(tx->{
            jdbc.update("UPDATE guard_quick_check_session SET start_status=?,last_error=?,update_time=?,version=version+1 WHERE tenant_id=? AND session_id=?",success?"STARTED":"START_UNKNOWN",success?null:(error==null||error.isBlank()?"命令结果待核实，请勿重复开始":error),now(),tenant,id);
            action(tenant,id,success?"STARTED":"START_UNKNOWN",null);
        });
    }
    public Map<String,Object> report(long tenant,String session) {
        var list=jdbc.queryForList("SELECT report_data,fetched_at FROM guard_quick_check_report WHERE tenant_id=? AND session_id=?",tenant,session);
        return list.isEmpty()?Map.of():list.get(0);
    }
    /** [IOT-DEPLOY] 2026-11-08 app report-url view: supplier RESULT callback payloads live in the
     * tenant-less inbox keyed by serial+reportId; retries with a changed status/URL are appended as
     * new rows (never overwritten), so the newest row per reportId wins and only COMPLETED rows
     * with a non-blank reportUrl yield a value. Payload parse failures degrade to "no link". */
    public Map<String,String> reportUrls(String serial,Collection<String> reportIds) {
        if(reportIds==null || reportIds.isEmpty()) return Map.of();
        var marks=String.join(",",Collections.nCopies(reportIds.size(),"?"));
        var args=new Object[reportIds.size()+1];
        args[0]=serial;
        int i=1;for(var id:reportIds) args[i++]=id;
        var latest=new LinkedHashMap<String,String>();
        for(var row:jdbc.queryForList("SELECT report_id,payload_json FROM guard_callback_inbox WHERE event_kind='RESULT' AND serial_no=? AND report_id IN ("+marks+") ORDER BY id",args))
            latest.put(row.get("report_id").toString(),row.get("payload_json").toString());
        var urls=new LinkedHashMap<String,String>();
        latest.forEach((id,payload)->{
            try {
                var tree=JsonUtils.parseTree(payload);
                if("COMPLETED".equals(tree.path("status").asText())) {
                    String url=tree.path("reportUrl").asText("");
                    if(!url.isBlank()) urls.put(id,url);
                }
            } catch(Exception ignored) { }
        });
        return urls;
    }
    public boolean requestStop(long tenant,String id,int version) {
        return tx.execute(tx->{
            int changed=jdbc.update("UPDATE guard_quick_check_session SET lifecycle_status='STOP_REQUESTED',version=version+1,update_time=? WHERE tenant_id=? AND session_id=? AND version=? AND lifecycle_status NOT IN ('STOP_REQUESTED','STOPPED','FINISHED')",now(),tenant,id,version);
            if(changed==1) action(tenant,id,"STOP_REQUESTED",null);
            return changed==1;
        });
    }
    public void stopResult(long tenant,String id,boolean success) {
        tx.executeWithoutResult(tx->{
            jdbc.update("UPDATE guard_quick_check_session SET lifecycle_status=CASE WHEN report_status='REPORT_READY' THEN 'FINISHED' ELSE ? END,active_device_id=CASE WHEN ?=1 OR report_status='REPORT_READY' THEN NULL ELSE active_device_id END,last_error=?,version=version+1,update_time=? WHERE tenant_id=? AND session_id=?",
                success?"STOPPED":"RECONCILIATION_REQUIRED",success?1:0,success?null:"停止结果待核实",now(),tenant,id);
            action(tenant,id,success?"STOPPED":"STOP_UNKNOWN",null);
        });
    }
    public void retry(long tenant,String id,int version) {
        if(jdbc.update("UPDATE guard_quick_check_session SET report_status='FETCH_RETRY',attempt_count=0,next_run_at=?,version=version+1 WHERE tenant_id=? AND session_id=? AND version=? AND notice_received_at IS NOT NULL AND report_status='FETCH_FAILED'",now(),tenant,id,version)!=1) throw error(409,"状态已变化或尚不允许重试");
        action(tenant,id,"RETRY_REQUESTED",null);
    }
    public void action(long tenant,String session,String action,String detail) {
        jdbc.update("INSERT INTO guard_quick_check_action (tenant_id,session_id,action,detail,occurred_at) VALUES (?,?,?,?,?)",tenant,session,action,detail,now());
    }
    public String createSubject(long tenant,String name) {
        String id=id();jdbc.update("INSERT INTO guard_device_subject (subject_id,tenant_id,name,create_time) VALUES (?,?,?,?)",id,tenant,name,now());return id;
    }
    public List<Map<String,Object>> subjects(long tenant) { return jdbc.queryForList("SELECT subject_id AS id,name FROM guard_device_subject WHERE tenant_id=? ORDER BY create_time DESC LIMIT 1000",tenant); }
    /** [IOT-DEPLOY] 2026-11-05 two-step bind flow (07 design T1): step-1 user-device association.
     * Idempotent per (tenant,member,device); concurrent duplicates converge to the existing row. */
    public Map<String,Object> bindUserDevice(long tenant,long member,long device) {
        var existing=jdbc.queryForList("SELECT * FROM guard_user_device WHERE tenant_id=? AND member_id=? AND device_id=?",tenant,member,device);
        if(!existing.isEmpty()) {existing.get(0).put("new_binding",false);return existing.get(0);}
        try {
            return tx.execute(status->{
                jdbc.update("INSERT INTO guard_user_device (tenant_id,member_id,device_id,create_time) VALUES (?,?,?,?)",tenant,member,device,now());
                var row=jdbc.queryForMap("SELECT * FROM guard_user_device WHERE tenant_id=? AND member_id=? AND device_id=?",tenant,member,device);
                row.put("new_binding",true);return row;
            });
        } catch(DuplicateKeyException concurrent) {
            var row=jdbc.queryForMap("SELECT * FROM guard_user_device WHERE tenant_id=? AND member_id=? AND device_id=?",tenant,member,device);
            row.put("new_binding",false);return row;
        }
    }
    /** [IOT-DEPLOY] App my-list: only subjects owned by the member (07 T2); admin subjects (owner NULL) stay invisible.
     * 2026-11-07 home flow: hub_device_id is exposed so the App can map subject -> control-hub. */
    public List<Map<String,Object>> mySubjects(long tenant,long member) {
        return jdbc.queryForList("SELECT subject_id AS id,name,hub_device_id FROM guard_device_subject WHERE tenant_id=? AND owner_member_id=? ORDER BY create_time DESC LIMIT 100",tenant,member);
    }
    /** [IOT-DEPLOY] 2026-11-06 admin member guard view: subjects the member owns or is granted.
     * role/enabled come from the member's grant row; owner-created subjects without a grant row still show. */
    public List<Map<String,Object>> memberSubjects(long tenant,long member) {
        return jdbc.queryForList(
            "SELECT s.subject_id AS id,s.name,s.owner_member_id,s.hub_device_id,s.create_time,g.role,g.enabled AS grant_enabled " +
            "FROM guard_device_subject s LEFT JOIN guard_subject_member g ON g.tenant_id=s.tenant_id AND g.subject_id=s.subject_id AND g.member_id=? " +
            "WHERE s.tenant_id=? AND (s.owner_member_id=? OR g.member_id IS NOT NULL) ORDER BY s.create_time DESC",member,tenant,member);
    }
    /** [IOT-DEPLOY] 2026-11-06 admin member guard view: devices bound to the given subjects. */
    public List<Map<String,Object>> subjectDevices(long tenant,Collection<String> subjects) {
        if(subjects==null || subjects.isEmpty()) return List.of();
        var marks=String.join(",",Collections.nCopies(subjects.size(),"?"));
        var args=new Object[subjects.size()+1];
        args[0]=tenant;
        int i=1;for(var s:subjects) args[i++]=s;
        return jdbc.queryForList("SELECT subject_id,device_id,hub_device_id,update_time FROM guard_subject_device WHERE tenant_id=? AND subject_id IN ("+marks+") ORDER BY device_id",args);
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard: single subject row incl. hub for devices-by-hub paging. */
    public Map<String,Object> subjectRow(long tenant,String subject) {
        var rows=jdbc.queryForList("SELECT subject_id AS id,name,owner_member_id,hub_device_id,create_time FROM guard_device_subject WHERE tenant_id=? AND subject_id=?",tenant,subject);
        if(rows.isEmpty()) throw error(404,"守护对象不存在");
        return rows.get(0);
    }
    /** [IOT-DEPLOY] 2026-11-14 admin devices-page hub fallback: App step-2 bind copies the hub onto the
     * binding rows only (the subject row stays NULL until admin sets one), so the devices page reads the
     * newest binding-row hub for App-created subjects. Read-only, no 404 — NULL means "no hub known". */
    public Long bindingHub(long tenant,String subject) {
        var rows=jdbc.queryForList("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=? AND subject_id=? AND hub_device_id IS NOT NULL ORDER BY update_time DESC LIMIT 1",tenant,subject);
        return rows.isEmpty()?null:((Number)rows.get(0).get("hub_device_id")).longValue();
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard rename: name uniqueness stays scoped to the same owner
     * (same rule as createMemberSubject); admin may rename any subject in the tenant. */
    public void renameSubject(long tenant,String subject,String name) {
        var row=subjectRow(tenant,subject);
        long owner=((Number)row.get("owner_member_id")).longValue();
        if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND owner_member_id=? AND name=? AND subject_id<>?",Long.class,tenant,owner,name,subject)>0)
            throw error(409,"该会员已有同名守护对象");
        jdbc.update("UPDATE guard_device_subject SET name=? WHERE tenant_id=? AND subject_id=?",name,tenant,subject);
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard create: owner + hub_device_id (hub existence is validated
     * by Service via the IoT API). 2026-11-14 hub↔subject 1:1 (user rule) is enforced here too. Blank
     * name gets an auto-numbered default; duplicate names under the same owner are rejected (same rule
     * as 07 T2 createOwnedSubject). */
    public String createMemberSubject(long tenant,long member,String name,Long hub) {
        if(hub!=null) ensureHub1v1(tenant,hub,null);
        if(name!=null && !name.isBlank()) {
            String trimmed=name.trim();
            if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND owner_member_id=? AND name=?",Long.class,tenant,member,trimmed)>0)
                throw error(409,"该会员已有同名守护对象");
            String id=id();jdbc.update("INSERT INTO guard_device_subject (subject_id,tenant_id,name,owner_member_id,hub_device_id,create_time) VALUES (?,?,?,?,?,?)",id,tenant,trimmed,member,hub,now());return id;
        }
        for(int i=1;i<=100;i++) {
            String candidate=i==1?"我的守护":"我的守护"+i;
            if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND owner_member_id=? AND name=?",Long.class,tenant,member,candidate)==0) {
                String id=id();jdbc.update("INSERT INTO guard_device_subject (subject_id,tenant_id,name,owner_member_id,hub_device_id,create_time) VALUES (?,?,?,?,?,?)",id,tenant,candidate,member,hub,now());return id;
            }
        }
        throw error(409,"默认名称编号已达上限，请手动输入守护名称");
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard: device ids already bound to one subject (bound marks in the hub page). */
    public List<Long> subjectDeviceIds(long tenant,String subject) {
        return jdbc.queryForList("SELECT device_id FROM guard_subject_device WHERE tenant_id=? AND subject_id=?",Long.class,tenant,subject);
    }
    /** [IOT-DEPLOY] Owner-scoped subject creation (07 T2); duplicate name for same owner is rejected (K5 confirmed). */
    public String createOwnedSubject(long tenant,long member,String name) {
        if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND owner_member_id=? AND name=?",Long.class,tenant,member,name)>0)
            throw error(409,"该守护角色名称已存在");
        String id=id();jdbc.update("INSERT INTO guard_device_subject (subject_id,tenant_id,name,owner_member_id,create_time) VALUES (?,?,?,?,?)",id,tenant,name,member,now());return id;
    }
    /** [IOT-DEPLOY] Step-2 group binding (07 T3): T1 association + subject ownership, then the unified
     * bind core (2026-11-14 rule, App-first). Re-submitting the same binding is idempotent. OWNER grant
     * runs in its own transaction in Service.
     * 2026-11-09 demo override: a device already bound to ANOTHER subject (typically another member's
     * group) is re-bound to the requesting subject (last-write-wins) instead of the v1 409 "no rebind";
     * the old member can re-add the device later to take it back. Old reports stay non-inherited
     * (owned() subject match still 403s) and the member's step-1 guard_user_device claim is kept (same
     * rule as unassign). 2026-11-14 admin assign() joins the SAME rule (user: 以小程序为准). */
    public Map<String,Object> bindSubjectDevice(long tenant,long member,long device,String subject,Long hubOverride) {
        return tx.execute(status->{
            if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_user_device WHERE tenant_id=? AND member_id=? AND device_id=?",Long.class,tenant,member,device)!=1)
                throw error(403,"请先添加该设备");
            var rows=jdbc.queryForList("SELECT subject_id AS id,name FROM guard_device_subject WHERE tenant_id=? AND subject_id=? AND owner_member_id=?",tenant,subject,member);
            if(rows.isEmpty()) throw error(403,"守护角色不存在或不属于当前用户");
            var bind=bindRowLocked(tenant,device,subject,hubOverride);
            var row=new LinkedHashMap<String,Object>();
            row.put("subjectId",subject);row.put("subjectName",rows.get(0).get("name"));
            row.put("deviceId",device);row.put("hubDeviceId",bind.hub());row.put("firstBinding",bind.first());return row;
        });
    }
    /** [IOT-DEPLOY] 2026-11-17 App self-service bind-hub ownership check: only the subject's
     * owner member may set its hub (same ownership rule as bindSubjectDevice's subject lookup). */
    public boolean ownedSubject(long tenant,long member,String subject) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND subject_id=? AND owner_member_id=?",Long.class,tenant,subject,member)==1;
    }
    /** [IOT-DEPLOY] 2026-11-14 unified bind core (user rule: admin 与小程序一致，以小程序为准 +
     * 主控设备ID↔守护ID 1v1 暂时约束). Caller must hold the transaction and have validated device
     * existence + subject scope. hubOverride non-null (the device IS a control-hub, IoT hubIdentityById
     * verdict): ensureHub1v1, write the subject row hub (先绑定主控设备ID), cascade that subject's
     * existing binding rows, then upsert this device's binding row with hub = its own id. Null (normal
     * device): the subject row must already carry a hub (409 guides otherwise), the binding row copies
     * it. Re-bind across subjects is last-write-wins. Returns whether the binding row was newly
     * created plus the hub actually written. */
    private record BindResult(boolean first,Long hub) { }
    private BindResult bindRowLocked(long tenant,long device,String subject,Long hubOverride) {
        var existing=jdbc.queryForList("SELECT subject_id FROM guard_subject_device WHERE tenant_id=? AND device_id=? FOR UPDATE",tenant,device);
        Long hub=hubOverride;
        if(hubOverride==null) {
            var rows=jdbc.queryForList("SELECT hub_device_id FROM guard_device_subject WHERE tenant_id=? AND subject_id=?",tenant,subject);
            if(rows.isEmpty()) throw error(404,"守护对象不存在");
            hub=rows.get(0).get("hub_device_id")==null?null:((Number)rows.get(0).get("hub_device_id")).longValue();
            if(hub==null) throw error(409,"该守护对象未绑定主控设备，请先绑定主控设备");
        } else {
            ensureHub1v1(tenant,hubOverride,subject);
            jdbc.update("UPDATE guard_device_subject SET hub_device_id=? WHERE tenant_id=? AND subject_id=?",hubOverride,tenant,subject);
            jdbc.update("UPDATE guard_subject_device SET hub_device_id=?,update_time=? WHERE tenant_id=? AND subject_id=?",hubOverride,now(),tenant,subject);
        }
        if(existing.isEmpty()) {
            jdbc.update("INSERT INTO guard_subject_device (tenant_id,device_id,subject_id,hub_device_id,update_time) VALUES (?,?,?,?,?)",tenant,device,subject,hub,now());
            return new BindResult(true,hub);
        }
        jdbc.update("UPDATE guard_subject_device SET subject_id=?,hub_device_id=?,update_time=? WHERE tenant_id=? AND device_id=?",subject,hub,now(),tenant,device);
        return new BindResult(false,hub);
    }
    /** [IOT-DEPLOY] 2026-11-14 暂时约束（user rule）: hub_device_id ↔ subject 1:1 within the tenant —
     * one control-hub serves exactly one subject. subject=null (create path) excludes nothing; an
     * existing row for the same hub under ANOTHER subject is a 409. Called inside the binding
     * transaction. DB guard: uk_gds_hub_1v1 (sql/mysql/20261114_guard_hub_subject_1v1.sql). */
    private void ensureHub1v1(long tenant,long hub,String subject) {
        var rows=subject==null
            ? jdbc.queryForList("SELECT subject_id FROM guard_device_subject WHERE tenant_id=? AND hub_device_id=?",tenant,hub)
            : jdbc.queryForList("SELECT subject_id FROM guard_device_subject WHERE tenant_id=? AND hub_device_id=? AND subject_id<>?",tenant,hub,subject);
        if(!rows.isEmpty()) throw error(409,"该主控设备已绑定其他守护对象，主控与守护对象暂为1对1关系");
    }
    private void subjectExists(long tenant,String subject) {
        if(jdbc.queryForObject("SELECT COUNT(*) FROM guard_device_subject WHERE tenant_id=? AND subject_id=?",Long.class,tenant,subject)!=1) throw error(404,"守护对象不存在");
    }
    /** [IOT-DEPLOY] 2026-11-14 admin assign joins the App rule (user: 以小程序为准): same bindRowLocked
     * core — control-hub device sets the subject row hub (先绑定主控设备ID) under the 1:1 guard, normal
     * device requires an existing subject hub; re-bind across subjects is last-write-wins (the v1 409
     * "首版不允许直接换绑" is retired — old reports and active sessions stay non-inherited per
     * owned()/unassign semantics). */
    public void assign(long tenant,long device,String subject,Long hubOverride) {
        tx.executeWithoutResult(tx->{
            subjectRow(tenant,subject); // 404 when missing; the hub copy follows the unified rule
            bindRowLocked(tenant,device,subject,hubOverride);
        });
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard unbind: delete the subject-device row only — the App
     * step-1 user-device association stays, so the member can re-bind later without re-claiming. */
    public void unassign(long tenant,long device,String subject) {
        tx.executeWithoutResult(tx->{
            var existing=jdbc.queryForList("SELECT subject_id FROM guard_subject_device WHERE tenant_id=? AND device_id=? FOR UPDATE",tenant,device);
            if(existing.isEmpty()) throw error(404,"设备未绑定任何守护对象");
            if(!Objects.equals(existing.get(0).get("subject_id"),subject)) throw error(409,"设备绑定在其他守护对象下，请先在原守护下解绑");
            jdbc.update("DELETE FROM guard_subject_device WHERE tenant_id=? AND device_id=?",tenant,device);
        });
    }
    /** [IOT-DEPLOY] Unbind guard: an ACTIVE session may still have a physical command in flight. */
    public boolean activeSession(long tenant,long device) {
        return !jdbc.queryForList("SELECT session_id FROM guard_quick_check_session WHERE tenant_id=? AND device_id=? AND lifecycle_status='ACTIVE'",tenant,device).isEmpty();
    }
    /** [IOT-DEPLOY] 2026-11-07 admin member-guard update-hub: subject row change cascades to already
     * bound rows (same rule as the App bind copy) so every reader sees one hub value. */
    public void updateSubjectHub(long tenant,String subject,Long hub) {
        tx.executeWithoutResult(tx->{
            subjectRow(tenant,subject);
            if(hub!=null) ensureHub1v1(tenant,hub,subject);
            jdbc.update("UPDATE guard_device_subject SET hub_device_id=? WHERE tenant_id=? AND subject_id=?",hub,tenant,subject);
            jdbc.update("UPDATE guard_subject_device SET hub_device_id=?,update_time=? WHERE tenant_id=? AND subject_id=?",hub,now(),tenant,subject);
        });
    }
    /** [IOT-DEPLOY] App rebind replaces the old hub relation in one local transaction.
     * Keep subjects, device ownership and historical reports; clear only the old hub links.
     * Tenant scope and row locks apply in both deployment modes. Repeating the same bind is safe;
     * clear the old relation before assigning the new one to preserve the unique hub index. */
    public void replaceSubjectHub(long tenant,String subject,long hub) {
        tx.executeWithoutResult(tx->{
            var locked=jdbc.queryForList("SELECT subject_id FROM guard_device_subject WHERE tenant_id=? AND (subject_id=? OR hub_device_id=?) ORDER BY subject_id FOR UPDATE",tenant,subject,hub);
            if(locked.stream().noneMatch(row->Objects.equals(row.get("subject_id"),subject)))
                throw error(404,"守护对象不存在");
            jdbc.update("UPDATE guard_subject_device SET hub_device_id=NULL,update_time=? WHERE tenant_id=? AND hub_device_id=? AND subject_id<>?",now(),tenant,hub,subject);
            jdbc.update("UPDATE guard_device_subject SET hub_device_id=NULL WHERE tenant_id=? AND hub_device_id=? AND subject_id<>?",tenant,hub,subject);
            jdbc.update("UPDATE guard_device_subject SET hub_device_id=? WHERE tenant_id=? AND subject_id=?",hub,tenant,subject);
            jdbc.update("UPDATE guard_subject_device SET hub_device_id=?,update_time=? WHERE tenant_id=? AND subject_id=?",hub,now(),tenant,subject);
        });
    }
    /** [IOT-DEPLOY] 2026-11-10 control-hub screen (11 design §2 H1/H2): subjects under one hub.
     * Tenant comes from the IoT hub-device row (service-level X-Hub-Id resolution); explicit
     * tenant predicates keep JDBC tenant-safe. Admin subjects (owner NULL) under the hub are
     * visible to the screen too — the hub sees its household, not one member's list. */
    public List<Map<String,Object>> hubSubjects(long tenant,long hub) {
        return jdbc.queryForList("SELECT subject_id AS subjectId,name FROM guard_device_subject WHERE tenant_id=? AND hub_device_id=? ORDER BY create_time DESC LIMIT 100",tenant,hub);
    }
    /** [IOT-DEPLOY] 2026-11-14 14 设计 §5 admin overview + 2026-11-15 语义修正（user rule：家属↔中控
     * 绑定由 guard_device_subject.owner_member_id + hub_device_id 承载，不是 guard_user_device）：
     * hub 关联家属 = 守护对象 owner ∪ 启用的授权成员（guard_subject_member）。hubImToken 上线
     * 自愈批量建好友也用同一集合。Read-only; nickname 解析在前端（member 模块）。 */
    public List<Map<String,Object>> hubMembers(long tenant,long hub) {
        return jdbc.queryForList(
            "SELECT m.memberId AS memberId, MAX(m.bindTime) AS bindTime FROM (" +
            "  SELECT s.owner_member_id AS memberId, s.create_time AS bindTime FROM guard_device_subject s" +
            "   WHERE s.tenant_id=? AND s.hub_device_id=? AND s.owner_member_id IS NOT NULL" +
            "  UNION ALL" +
            "  SELECT g.member_id AS memberId, g.update_time AS bindTime FROM guard_subject_member g" +
            "   JOIN guard_device_subject s ON s.tenant_id=g.tenant_id AND s.subject_id=g.subject_id" +
            "   WHERE s.tenant_id=? AND s.hub_device_id=? AND g.enabled=1" +
            " ) m GROUP BY m.memberId ORDER BY bindTime DESC LIMIT 100",tenant,hub,tenant,hub);
    }
    /** [IOT-DEPLOY] 2026-11-15 IM hub-shadow closure: the hub a device's subject binding carries
     * (guard_subject_device.hub_device_id). First non-null row wins — step-2 guarantees 1v1; NULL when
     * the device has never been bound to a subject (fresh step-1 bind: no hub relation yet). */
    public Long deviceHub(long tenant,long device) {
        var rows=jdbc.queryForList("SELECT hub_device_id FROM guard_subject_device WHERE tenant_id=? AND device_id=? LIMIT 1",tenant,device);
        return rows.isEmpty() || rows.get(0).get("hub_device_id")==null ? null
                : ((Number)rows.get(0).get("hub_device_id")).longValue();
    }
    /** [IOT-DEPLOY] 2026-11-15 IM hub-shadow closure: the subject row's hub (set by binding a hub device
     * or admin preset). NULL = not set yet (409 in bindRowLocked guards the normal-device step-2 path). */
    public Long subjectHub(long tenant,String subject) {
        var rows=jdbc.queryForList("SELECT hub_device_id FROM guard_device_subject WHERE tenant_id=? AND subject_id=? LIMIT 1",tenant,subject);
        return rows.isEmpty() || rows.get(0).get("hub_device_id")==null ? null
                : ((Number)rows.get(0).get("hub_device_id")).longValue();
    }
    /** [IOT-DEPLOY] 2026-11-10 hub binding check (11 design §2): one device's subject-device row with
     * hub match enforcement. Devices without a binding row are invisible to the hub (D11: unbound
     * devices are not shown/operable); a mismatched hub_device_id is a cross-hub probe (403).
     * Read-only and idempotent — used by H1 assembly, H3 scoping and H4 session/start checks. */
    public Map<String,Object> hubBinding(long tenant,long hub,long device) {
        var rows=jdbc.queryForList("SELECT subject_id,hub_device_id FROM guard_subject_device WHERE tenant_id=? AND device_id=?",tenant,device);
        if(rows.isEmpty()) throw error(403,"设备未绑定守护对象");
        var row=rows.get(0);
        Object h=row.get("hub_device_id");
        if(h==null || ((Number)h).longValue()!=hub) throw error(403,"设备不属于该主控");
        return row;
    }
    /** [IOT-DEPLOY] 2026-11-10 hub session check (11 design §2 H4): session readable by the hub whose
     * binding owns the session device — device-scoped, NOT member-scoped (hub sessions store
     * member_id=0; the member-side owned() view 403s them by design). Subject mismatch after a
     * re-bind keeps old records un-inherited (same rule as owned()). */
    public Map<String,Object> hubSession(long tenant,long hub,String id) {
        var row=session(tenant,id);
        var binding=hubBinding(tenant,hub,((Number)row.get("device_id")).longValue());
        if(!Objects.equals(binding.get("subject_id"),row.get("subject_id"))) throw error(403,"设备已换绑，旧记录不随主控");
        return row;
    }
    /** [IOT-DEPLOY] 2026-11-10 hub history (11 design §2 H3): device-scoped sessions of ANY initiator
     * (member-started and hub-started member_id=0 rows alike), newest first. Caller enforces the hub
     * binding first; pagination mirrors the member history endpoint. */
    public List<Map<String,Object>> hubHistory(long tenant,long device,int page,int size) {
        return querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.tenant_id=? AND s.device_id=? ORDER BY s.create_time DESC,s.session_id DESC LIMIT ? OFFSET ?",tenant,device,size,(page-1)*size);
    }
    public long hubHistoryCount(long tenant,long device) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM guard_quick_check_session WHERE tenant_id=? AND device_id=?",Long.class,tenant,device);
    }
    /** [IOT-DEPLOY] Group role per 2026-11-05 A-light decision. Legacy overload keeps existing role
     * (a pure enable/disable revoke must not silently rewrite ownership); null role means "no role change". */
    static final Set<String> SUBJECT_ROLES=Set.of("OWNER","MEMBER","VIEWER");
    public void grant(long tenant,String subject,long member,boolean enabled) { grant(tenant,subject,member,enabled,null); }
    public void grant(long tenant,String subject,long member,boolean enabled,String role) {
        if(role!=null && !SUBJECT_ROLES.contains(role)) throw error(400,"角色无效，仅支持 OWNER/MEMBER/VIEWER");
        tx.executeWithoutResult(tx->{
            subjectExists(tenant,subject);
            int changed=role==null
                ? jdbc.update("UPDATE guard_subject_member SET enabled=?,update_time=? WHERE tenant_id=? AND subject_id=? AND member_id=?",enabled?1:0,now(),tenant,subject,member)
                : jdbc.update("UPDATE guard_subject_member SET enabled=?,role=?,update_time=? WHERE tenant_id=? AND subject_id=? AND member_id=?",enabled?1:0,role,now(),tenant,subject,member);
            if(changed==0) {
                try {jdbc.update("INSERT INTO guard_subject_member (tenant_id,subject_id,member_id,enabled,role,update_time) VALUES (?,?,?,?,?,?)",tenant,subject,member,enabled?1:0,role==null?"MEMBER":role,now());}
                catch(DuplicateKeyException concurrent) {
                    if(role==null) jdbc.update("UPDATE guard_subject_member SET enabled=?,update_time=? WHERE tenant_id=? AND subject_id=? AND member_id=?",enabled?1:0,now(),tenant,subject,member);
                    else jdbc.update("UPDATE guard_subject_member SET enabled=?,role=?,update_time=? WHERE tenant_id=? AND subject_id=? AND member_id=?",enabled?1:0,role,now(),tenant,subject,member);
                }
            }
        });
    }
}
