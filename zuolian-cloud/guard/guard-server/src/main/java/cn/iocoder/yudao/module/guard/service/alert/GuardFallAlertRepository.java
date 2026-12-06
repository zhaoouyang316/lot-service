package cn.iocoder.yudao.module.guard.service.alert;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import cn.iocoder.yudao.framework.common.exception.ServiceException;

/** [IOT-DEPLOY] Guard-owned fall alert persistence on JDBC (no MyBatis interceptor).
 * Explicit tenant predicates; consumes IoT alarm events only via the realtime bus, never IoT tables.
 * One row per recipient; (event_id, member_id) unique converges Redis Pub/Sub multi-instance redelivery
 * (same dedup rule as guard_callback_inbox). notify/lease columns are reserved for the phase-2 push worker.
 * 2026-11-14 table-spec (sql/mysql/20261114_guard_table_spec.sql): guard_fall_alert.id renamed to
 * alert_id (auto-increment id took over the PK); AS alias keeps the legacy Map key "id" unchanged. */
public class GuardFallAlertRepository {
    final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    public GuardFallAlertRepository(DataSource source) {
        jdbc=new JdbcTemplate(source); tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    }
    static Timestamp now() { return Timestamp.from(Instant.ofEpochMilli(System.currentTimeMillis())); }
    static String id() { return UUID.randomUUID().toString().replace("-",""); }
    static ServiceException error(int code,String text) { return new ServiceException(code,text); }
    /** [IOT-DEPLOY] Recipient expansion: device -> subject -> enabled members (same JOIN as
     * GuardRealtimeSocket.refreshAccess / GuardDeviceRepository.access). A device maps to one subject;
     * each granted member is one alert recipient. */
    public List<Map<String,Object>> recipients(long tenant,long device) {
        return jdbc.queryForList("SELECT d.subject_id,m.member_id FROM guard_subject_device d JOIN guard_subject_member m ON m.tenant_id=d.tenant_id AND m.subject_id=d.subject_id WHERE d.tenant_id=? AND d.device_id=? AND m.enabled=1",tenant,device);
    }
    /** [IOT-DEPLOY] Idempotent per (event_id, member_id): a redelivered event converges to the existing
     * row (returns false), never a duplicate alert. Initial notify_status=WAITING is reserved for phase-2.
     * alert_type: FALL/HEARTBEAT/HELP (2026-11-24 三源泛化；存量库执行 20261124_guard_fall_alert_types.sql). */
    public boolean saveAlert(long tenant,String eventId,long device,String subject,long member,String imei,String alertType,int fallStatus,String alarmData,long receivedAt) {
        try {
            jdbc.update("INSERT INTO guard_fall_alert (alert_id,tenant_id,event_id,device_id,subject_id,member_id,imei,alert_type,fall_status,alarm_data,received_at,notify_status,read_status,version,create_time,update_time) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id(),tenant,eventId,device,subject,member,imei,alertType,fallStatus,alarmData,new Timestamp(receivedAt),"WAITING",0,1,now(),now());
            return true;
        } catch(DuplicateKeyException duplicate) { return false; }
    }
    private static void page(int page,int size) {
        if(page<1 || page>10000 || size<1 || size>100) throw error(400,"分页参数无效");
    }
    /** App member-scoped alert page (newest first); only the member's own recipient rows. */
    public List<Map<String,Object>> alertPage(long tenant,long member,int page,int size) {
        page(page,size);
        return jdbc.queryForList("SELECT a.* FROM guard_fall_alert a WHERE a.tenant_id=? AND a.member_id=? ORDER BY a.create_time DESC,a.alert_id DESC LIMIT ? OFFSET ?",tenant,member,size,(page-1)*size);
    }
    public long alertCount(long tenant,long member) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM guard_fall_alert WHERE tenant_id=? AND member_id=?",Long.class,tenant,member);
    }
    /** App single alert: ownership enforced (member_id must match), 404 when missing or not owned. */
    public Map<String,Object> alert(long tenant,long member,String id) {
        var rows=jdbc.queryForList("SELECT a.* FROM guard_fall_alert a WHERE a.tenant_id=? AND a.member_id=? AND a.alert_id=?",tenant,member,id);
        if(rows.isEmpty()) throw error(404,"告警不存在"); return rows.get(0);
    }
    /** App mark-read: idempotent, scoped to the owner; returns true when a row changed. */
    public boolean markRead(long tenant,long member,String id) {
        return jdbc.update("UPDATE guard_fall_alert SET read_status=1,update_time=? WHERE tenant_id=? AND member_id=? AND alert_id=? AND read_status=0",now(),tenant,member,id)==1;
    }
    /** Admin tenant-level alert page (all recipients); device/member/alertType/handleStatus filters are optional. */
    public List<Map<String,Object>> adminPage(long tenant,int page,int size,Long device,Long member,String alertType,String handleStatus) {
        page(page,size);
        var sql=new StringBuilder("SELECT a.* FROM guard_fall_alert a WHERE a.tenant_id=?");
        var args=new ArrayList<Object>(); args.add(tenant);
        if(device!=null) { sql.append(" AND device_id=?"); args.add(device); }
        if(member!=null) { sql.append(" AND member_id=?"); args.add(member); }
        if(alertType!=null && !alertType.isBlank()) { sql.append(" AND alert_type=?"); args.add(alertType); }
        if(handleStatus!=null && !handleStatus.isBlank()) { sql.append(" AND handle_status=?"); args.add(handleStatus); }
        sql.append(" ORDER BY a.create_time DESC,a.alert_id DESC LIMIT ? OFFSET ?"); args.add(size); args.add((page-1)*size);
        return jdbc.queryForList(sql.toString(),args.toArray());
    }
    public long adminCount(long tenant,Long device,Long member,String alertType,String handleStatus) {
        var sql=new StringBuilder("SELECT COUNT(*) FROM guard_fall_alert WHERE tenant_id=?");
        var args=new ArrayList<Object>(); args.add(tenant);
        if(device!=null) { sql.append(" AND device_id=?"); args.add(device); }
        if(member!=null) { sql.append(" AND member_id=?"); args.add(member); }
        if(alertType!=null && !alertType.isBlank()) { sql.append(" AND alert_type=?"); args.add(alertType); }
        if(handleStatus!=null && !handleStatus.isBlank()) { sql.append(" AND handle_status=?"); args.add(handleStatus); }
        return jdbc.queryForObject(sql.toString(),Long.class,args.toArray());
    }
    public Map<String,Object> adminAlert(long tenant,String id) {
        var rows=jdbc.queryForList("SELECT a.* FROM guard_fall_alert a WHERE a.tenant_id=? AND a.alert_id=?",tenant,id);
        if(rows.isEmpty()) throw error(404,"告警不存在"); return rows.get(0);
    }
    /** Admin handle one alert (04 §7.3 一期人工处理)：CONFIRMED 已确认 / FALSE_ALARM 误报；
     * 重复处理覆盖更新处理人/时间（幂等写，乐观版本递增）。 */
    public Map<String,Object> handle(long tenant,String id,String handleStatus,String handlerType,String handlerId,String remark) {
        int updated=jdbc.update("UPDATE guard_fall_alert SET handle_status=?,handler_type=?,handler_id=?,handle_time=?,handle_remark=?,version=version+1,update_time=? WHERE tenant_id=? AND alert_id=?",
                handleStatus,handlerType,handlerId,now(),remark,now(),tenant,id);
        if(updated!=1) throw error(404,"告警不存在");
        return adminAlert(tenant,id);
    }
}
