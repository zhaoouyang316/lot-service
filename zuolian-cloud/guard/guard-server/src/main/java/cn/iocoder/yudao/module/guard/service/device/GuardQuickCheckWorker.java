package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.module.guard.framework.zhongwuyun.GuardSimpleReportClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;

/** [IOT-DEPLOY] Durable inbox polling, independent of App refresh and JVM memory.
 * Exact serial/report association; CAS/60s lease; bounded query retries (15s HTTP timeout).
 * No start/stop retries. Requires Guard DB; real standalone topology still needs acceptance.
 */
@Component
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardQuickCheckWorker {
    private static final Logger LOG=LoggerFactory.getLogger(GuardQuickCheckWorker.class);
    @Resource private GuardDeviceRepository repo;
    @Resource private GuardSimpleReportClient client;
    @Resource private cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceApi iot;
    @Resource private org.springframework.core.env.Environment environment;
    @Scheduled(fixedDelayString="${guard.device.report-poll-ms:5000}")
    public void tick() {
        try { runOnce(); }
        catch(Exception ex) { LOG.warn("Guard quick-check worker failed: {}",ex.getClass().getSimpleName()); }
    }
    public void runOnce() {
        var jdbc=repo.jdbc;
        var tx=new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
        // Inbox commit precedes ACK; crashes before association recover on next poll.
        // [IOT-DEPLOY] Some QUICK sessions receive only RESULT. Narrow the scan using the
        // callback controller's serialized JSON, then verify the event type and status below.
        String reportSignal = "(event_kind='NOTICE' OR (event_kind='RESULT'"
                + " AND payload_json LIKE ? AND payload_json LIKE ?))";
        String quick = "%\"reportType\":\"QUICK\"%";
        String completed = "%\"status\":\"COMPLETED\"%";
        var notices=jdbc.queryForList("SELECT s.tenant_id, s.session_id AS id FROM guard_quick_check_session s WHERE s.report_status='WAITING_NOTICE' AND EXISTS (SELECT 1 FROM guard_callback_inbox i WHERE i.serial_no=s.serial_no AND i.report_id=s.report_id AND "+reportSignal+") LIMIT 100",quick,completed);
        for(var n:notices) tx.executeWithoutResult(t->{
            var session=repo.session(((Number)n.get("tenant_id")).longValue(),n.get("id").toString());
            // Existing Inbox uses a case-insensitive collation; require exact Java identity too.
            var candidates=jdbc.queryForList("SELECT serial_no,report_id,event_kind,payload_json FROM guard_callback_inbox WHERE report_id=? AND "+reportSignal+" ORDER BY CASE WHEN event_kind='NOTICE' THEN 0 ELSE 1 END,id",session.get("report_id"),quick,completed);
            var signal=candidates.stream().filter(x->Objects.equals(x.get("serial_no"),session.get("serial_no"))
                    && Objects.equals(x.get("report_id"),session.get("report_id")) && canFetchReport(x)).findFirst();
            if(signal.isEmpty()) return;
            int changed=jdbc.update("UPDATE guard_quick_check_session SET report_status='NOTICE_RECEIVED',notice_received_at=?,next_run_at=?,version=version+1,update_time=? WHERE tenant_id=? AND session_id=? AND report_status='WAITING_NOTICE'",GuardDeviceRepository.now(),GuardDeviceRepository.now(),GuardDeviceRepository.now(),n.get("tenant_id"),n.get("id"));
            if(changed==1) repo.action(((Number)n.get("tenant_id")).longValue(),n.get("id").toString(),"NOTICE_RECEIVED",signal.get().get("event_kind").toString());
        });
        var due=jdbc.queryForList("SELECT tenant_id, session_id AS id FROM guard_quick_check_session WHERE (report_status IN ('NOTICE_RECEIVED','FETCH_RETRY') AND next_run_at<=?) OR (report_status='FETCHING' AND lease_until<?) ORDER BY create_time LIMIT 10",GuardDeviceRepository.now(),GuardDeviceRepository.now());
        for(var task:due) {
            String owner=GuardDeviceRepository.id(),id=task.get("id").toString();long tenant=((Number)task.get("tenant_id")).longValue();
            boolean claimed=Boolean.TRUE.equals(tx.execute(t->{
                int n=jdbc.update("UPDATE guard_quick_check_session SET report_status='FETCHING',lease_owner=?,lease_until=?,attempt_count=attempt_count+1,version=version+1 WHERE tenant_id=? AND session_id=? AND ((report_status IN ('NOTICE_RECEIVED','FETCH_RETRY') AND next_run_at<=?) OR (report_status='FETCHING' AND lease_until<?))",owner,Timestamp.from(Instant.now().plusSeconds(60)),tenant,id,GuardDeviceRepository.now(),GuardDeviceRepository.now());
                if(n==1) repo.action(tenant,id,"FETCHING",null);return n==1;
            }));
            if(!claimed) continue;
            var row=repo.session(tenant,id);
            try {
                JsonNode raw=client.query(tenant,row.get("serial_no").toString(),row.get("report_id").toString());
                JsonNode data=validatedData(raw,row.get("serial_no").toString(),row.get("report_id").toString());
                tx.executeWithoutResult(t->{
                    int won=jdbc.update("UPDATE guard_quick_check_session SET report_status='REPORT_READY',report_ready_at=?,lifecycle_status='FINISHED',lease_owner=NULL,lease_until=NULL,last_error=NULL,version=version+1,update_time=? WHERE tenant_id=? AND session_id=? AND lease_owner=? AND report_status='FETCHING'",GuardDeviceRepository.now(),GuardDeviceRepository.now(),tenant,id,owner);
                    if(won==1) {
                        jdbc.update("INSERT INTO guard_quick_check_report (session_id,tenant_id,raw_response,report_data,fetched_at) VALUES (?,?,?,?,?)",id,tenant,raw.toString(),data.toString(),GuardDeviceRepository.now());
                        repo.action(tenant,id,"REPORT_READY",null);
                    }
                });
            } catch(Exception failure) {
                int attempts=((Number)row.get("attempt_count")).intValue();boolean terminal=attempts>=3;
                tx.executeWithoutResult(t->{
                    int won=jdbc.update("UPDATE guard_quick_check_session SET report_status=?,lease_owner=NULL,lease_until=NULL,next_run_at=?,last_error=?,version=version+1,update_time=? WHERE tenant_id=? AND session_id=? AND lease_owner=? AND report_status='FETCHING'",terminal?"FETCH_FAILED":"FETCH_RETRY",Timestamp.from(Instant.now().plusSeconds(attempts==1?10:30)),"简报暂不可用，请查看原始交互记录",GuardDeviceRepository.now(),tenant,id,owner);
                    if(won==1) repo.action(tenant,id,terminal?"FETCH_FAILED":"FETCH_RETRY",failure.getClass().getSimpleName());
                });
            }
        }
        acknowledgeReports();
    }
    private static boolean canFetchReport(Map<String,Object> event) {
        if ("NOTICE".equals(event.get("event_kind"))) return true;
        try {
            var payload=cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseTree(event.get("payload_json").toString());
            return "QUICK".equals(payload.path("reportType").asText()) && "COMPLETED".equals(payload.path("status").asText());
        } catch (RuntimeException malformed) {
            return false;
        }
    }
    private void acknowledgeReports() {
        for(var row:repo.querySessionRows("SELECT s.* FROM guard_quick_check_session s WHERE s.report_status='REPORT_READY' AND s.iot_acknowledged=0 AND (s.next_run_at IS NULL OR s.next_run_at<=?) ORDER BY s.next_run_at,s.session_id LIMIT 10",GuardDeviceRepository.now())) {
            long tenant=((Number)row.get("tenant_id")).longValue();
            try {
                String key=environment.getProperty("guard.device.iot-service-key", "");
                var response=iot.command(key,new cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceApi.Command(
                    ((Number)row.get("device_id")).longValue(),row.get("serial_no").toString(),row.get("report_id").toString(),"ack-report"),tenant).getCheckedData();
                if(Set.of("completed","stale-report").contains(response.get("status"))) repo.jdbc.update("UPDATE guard_quick_check_session SET iot_acknowledged=1,active_device_id=NULL WHERE tenant_id=? AND session_id=? AND report_status='REPORT_READY'",tenant,row.get("id"));
            } catch(Exception failure) {
                // Rotate unavailable confirmations; old tasks cannot starve new reports.
                repo.jdbc.update("UPDATE guard_quick_check_session SET next_run_at=? WHERE tenant_id=? AND session_id=? AND iot_acknowledged=0",Timestamp.from(Instant.now().plusSeconds(30)),tenant,row.get("id"));
            }
        }
    }
    static JsonNode validatedData(JsonNode raw,String serial,String report) {
        if(raw==null || !"200".equals(raw.path("code").asText()) || !raw.path("flag").asBoolean(false)) throw new IllegalStateException("报告未就绪");
        JsonNode data=raw.path("data");
        if(!data.isObject() || data.isEmpty()) throw new IllegalStateException("报告内容缺失");
        for(String field:List.of("reportId","report_id")) if(data.hasNonNull(field) && !report.equals(data.path(field).asText())) throw new IllegalStateException("报告号不匹配");
        for(String field:List.of("serialNo","serial_no")) if(data.hasNonNull(field) && !serial.equals(data.path(field).asText())) throw new IllegalStateException("设备号不匹配");
        JsonNode normalized=data.deepCopy();normalize(normalized);return normalized;
    }
    private static void normalize(JsonNode node) {
        if(node.isObject()) {
            var obj=(ObjectNode)node;
            var names=new ArrayList<String>();obj.fieldNames().forEachRemaining(names::add);
            for(String name:names) {
                JsonNode value=obj.path(name);
                if(value.isTextual() && value.asText().startsWith("https://healthtest.woosleep.cn/")) obj.put(name,"http://"+value.asText().substring(8));
                else normalize(value);
            }
        } else if(node.isArray()) node.forEach(GuardQuickCheckWorker::normalize);
    }
}
