package cn.iocoder.yudao.module.guard.service.voip;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/**
 * 微信 VOIP 三表持久化（guard 2026-11-14 表规范：自增 id + varchar(32) 业务键；JDBC 无 MyBatis 拦截器，
 * 显式租户谓词；与 callback inbox 同一 Guard 数据源）。
 *
 * <p>[IOT-DEPLOY] owner=guard-server; modes=integrated,standalone; state=MySQL only（无进程内状态）。
 * 通话状态机（status）：10呼叫中 → 20已接通 → 30已结束；10 → 40未接听/50已拒绝/60已取消（终态）。
 * 所有事件更新都带「当前状态」谓词，非法迁移（终态/倒退）更新 0 行 = 幂等忽略。
 */
public class GuardVoipRepository {
    final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    public GuardVoipRepository(DataSource source) {
        jdbc = new JdbcTemplate(source); tx = new TransactionTemplate(new DataSourceTransactionManager(source));
    }
    static Timestamp now() { return Timestamp.from(Instant.ofEpochMilli(System.currentTimeMillis())); }
    static String id() { return UUID.randomUUID().toString().replace("-", ""); }
    private static void page(int page, int size) {
        if (page < 1 || page > 10000 || size < 1 || size > 100) throw new IllegalArgumentException("分页参数无效");
    }

    // ==================== 设备注册 guard_voip_device ====================

    /** 建档/注册入口：幂等 upsert（uk tenant+hub），返回业务上是否新插入。 */
    public boolean upsertDevice(long tenant, long hub, String deviceName, String modelId) {
        try {
            jdbc.update("INSERT INTO guard_voip_device (tenant_id,hub_device_id,device_name,sn,model_id,register_status,create_time,update_time) VALUES (?,?,?,?,?,0,?,?)",
                    tenant, hub, deviceName, deviceName, modelId, now(), now());
            return true;
        } catch (DuplicateKeyException duplicate) { return false; }
    }
    /** 注册成功（幂等：状态非已注册才更新，清 last_error）。 */
    public void registerSuccess(long tenant, long hub) {
        jdbc.update("UPDATE guard_voip_device SET register_status=1,register_time=?,last_error=NULL,update_time=? WHERE tenant_id=? AND hub_device_id=? AND register_status<>1",
                now(), now(), tenant, hub);
    }
    /** 注册失败记录原因（已注册不回落：后续 addDevice 网络抖动不能把微信侧已注册的设备降级为失败）。 */
    public void registerFail(long tenant, long hub, String error) {
        jdbc.update("UPDATE guard_voip_device SET register_status=2,last_error=?,update_time=? WHERE tenant_id=? AND hub_device_id=? AND register_status<>1",
                cut(error, 256), now(), tenant, hub);
    }
    public Map<String, Object> device(long tenant, long hub) {
        var rows = jdbc.queryForList("SELECT * FROM guard_voip_device WHERE tenant_id=? AND hub_device_id=?", tenant, hub);
        return rows.isEmpty() ? null : rows.get(0);
    }
    /** 管理页分页（可选状态过滤；编号用 device_name LIKE）。 */
    public List<Map<String, Object>> devicePage(long tenant, int page, int size, Integer status, String nameLike) {
        page(page, size);
        var sql = new StringBuilder("SELECT * FROM guard_voip_device WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND register_status=?"); args.add(status); }
        if (nameLike != null && !nameLike.isBlank()) { sql.append(" AND device_name LIKE ?"); args.add("%" + nameLike.trim() + "%"); }
        sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?"); args.add(size); args.add((page - 1) * size);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
    public long deviceCount(long tenant, Integer status, String nameLike) {
        var sql = new StringBuilder("SELECT COUNT(*) FROM guard_voip_device WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND register_status=?"); args.add(status); }
        if (nameLike != null && !nameLike.isBlank()) { sql.append(" AND device_name LIKE ?"); args.add("%" + nameLike.trim() + "%"); }
        return jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
    }

    // ==================== 授权 guard_voip_auth ====================

    /** 授权结果上报幂等 upsert（uk tenant+member+hub）。微信侧为权威，本表是自报镜像。 */
    public void saveAuth(long tenant, long member, long hub, boolean authorized) {
        jdbc.update("INSERT INTO guard_voip_auth (tenant_id,member_id,hub_device_id,auth_status,auth_time,cancel_time,create_time,update_time) VALUES (?,?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE auth_status=VALUES(auth_status),auth_time=VALUES(auth_time),cancel_time=VALUES(cancel_time),update_time=VALUES(update_time)",
                tenant, member, hub, authorized ? 1 : 0, authorized ? now() : null, authorized ? null : now(), now(), now());
    }
    /** 已授权返回 1 行；未知（未上报）返回空 —— 预检对未知放行（微信实际弹窗兜底）。 */
    public Map<String, Object> auth(long tenant, long member, long hub) {
        var rows = jdbc.queryForList("SELECT * FROM guard_voip_auth WHERE tenant_id=? AND member_id=? AND hub_device_id=?", tenant, member, hub);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public List<Map<String, Object>> authPage(long tenant, int page, int size, Integer status, Long hub) {
        page(page, size);
        var sql = new StringBuilder("SELECT * FROM guard_voip_auth WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND auth_status=?"); args.add(status); }
        if (hub != null) { sql.append(" AND hub_device_id=?"); args.add(hub); }
        sql.append(" ORDER BY update_time DESC,id DESC LIMIT ? OFFSET ?"); args.add(size); args.add((page - 1) * size);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
    public long authCount(long tenant, Integer status, Long hub) {
        var sql = new StringBuilder("SELECT COUNT(*) FROM guard_voip_auth WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND auth_status=?"); args.add(status); }
        if (hub != null) { sql.append(" AND hub_device_id=?"); args.add(hub); }
        return jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
    }

    // ==================== 通话记录 guard_voip_call ====================

    /**
     * 家属绑定的中控（守护对象 owner ∪ 启用授权成员，含 hub_device_id；与 GuardDeviceRepository
     * hubMembers 同一身份集合的反向视图）—— 供小程序「我的设备 VOIP 状态」列表。
     */
    public List<Map<String, Object>> memberHubs(long tenant, long member) {
        return jdbc.queryForList(
            "SELECT s.subject_id, s.name, s.hub_device_id FROM guard_device_subject s" +
            " WHERE s.tenant_id=? AND s.owner_member_id=? AND s.hub_device_id IS NOT NULL" +
            " UNION" +
            " SELECT s.subject_id, s.name, s.hub_device_id FROM guard_device_subject s" +
            " JOIN guard_subject_member m ON m.tenant_id=s.tenant_id AND m.subject_id=s.subject_id" +
            " WHERE s.tenant_id=? AND m.member_id=? AND m.enabled=1 AND s.hub_device_id IS NOT NULL",
            tenant, member, tenant, member);
    }


    /** 主叫上报发起：一行（status=10 呼叫中）。调用前由 service 做 BUSY 预检。返回 call_id。 */
    public String createCall(long tenant, long member, long hub, int direction, int media) {
        String callId = id();
        jdbc.update("INSERT INTO guard_voip_call (tenant_id,call_id,member_id,hub_device_id,direction,media_type,status,start_time,create_time,update_time) VALUES (?,?,?,?,?,?,10,?,?,?)",
                tenant, callId, member, hub, direction, media, now(), now(), now());
        return callId;
    }
    /** 进行中通话（BUSY 预检/幂等重发）：呼叫中或已接通。 */
    public Map<String, Object> activeCall(long tenant, long member, long hub) {
        var rows = jdbc.queryForList("SELECT * FROM guard_voip_call WHERE tenant_id=? AND member_id=? AND hub_device_id=? AND status IN (10,20) ORDER BY id DESC LIMIT 1",
                tenant, member, hub);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public Map<String, Object> call(long tenant, String callId) {
        var rows = jdbc.queryForList("SELECT * FROM guard_voip_call WHERE tenant_id=? AND call_id=?", tenant, callId);
        return rows.isEmpty() ? null : rows.get(0);
    }
    /** 家属端最近上报时间（对账列；只由 member 通道调用）。 */
    public void touchMemberReport(long tenant, String callId) {
        jdbc.update("UPDATE guard_voip_call SET member_report_time=?,update_time=? WHERE tenant_id=? AND call_id=?", now(), now(), tenant, callId);
    }
    /** 设备端最近上报时间（对账列；只由 hub 通道调用）。 */
    public void touchDeviceReport(long tenant, String callId) {
        jdbc.update("UPDATE guard_voip_call SET device_report_time=?,update_time=? WHERE tenant_id=? AND call_id=?", now(), now(), tenant, callId);
    }

    /**
     * 事件状态机迁移（只进不退，SQL 谓词保证幂等）：
     * ANSWERED：10→20（写 connect_time）；HANGUP：20→30（写 end_time，reason=1 挂断）；
     * REJECTED：10→50（reason=2 拒接）；CANCELLED：10→60（reason=3 取消）。
     * 返回迁移后的行（更新 0 行 = 非法迁移/终态幂等忽略，返回原行）。
     */
    public Map<String, Object> applyEvent(long tenant, String callId, String event) {
        Timestamp t = now();
        switch (event) {
            case "ANSWERED" -> jdbc.update("UPDATE guard_voip_call SET status=20,connect_time=?,update_time=? WHERE tenant_id=? AND call_id=? AND status=10", t, t, tenant, callId);
            case "HANGUP" -> jdbc.update("UPDATE guard_voip_call SET status=30,end_time=?,end_reason=1,update_time=? WHERE tenant_id=? AND call_id=? AND status IN (10,20)", t, t, tenant, callId);
            case "REJECTED" -> jdbc.update("UPDATE guard_voip_call SET status=50,end_time=?,end_reason=2,update_time=? WHERE tenant_id=? AND call_id=? AND status=10", t, t, tenant, callId);
            case "CANCELLED" -> jdbc.update("UPDATE guard_voip_call SET status=60,end_time=?,end_reason=3,update_time=? WHERE tenant_id=? AND call_id=? AND status=10", t, t, tenant, callId);
            default -> throw new IllegalArgumentException("未知通话事件：" + event);
        }
        return call(tenant, callId);
    }

    /** 兜底扫描：呼叫中且超时的通话 → 未接听（reason=4）。返回本次闭合行数。 */
    public int sweepNoAnswer(int timeoutSeconds) {
        Timestamp threshold = Timestamp.from(Instant.now().minusSeconds(timeoutSeconds));
        return jdbc.update("UPDATE guard_voip_call SET status=40,end_time=?,end_reason=4,update_time=? WHERE status=10 AND start_time<?",
                now(), now(), threshold);
    }

    /** 家属端分页（只看自己的通话；可选状态过滤；未接计数单独查）。 */
    public List<Map<String, Object>> callPage(long tenant, long member, int page, int size, Integer status) {
        page(page, size);
        var sql = new StringBuilder("SELECT * FROM guard_voip_call WHERE tenant_id=? AND member_id=?");
        var args = new ArrayList<Object>(); args.add(tenant); args.add(member);
        if (status != null) { sql.append(" AND status=?"); args.add(status); }
        sql.append(" ORDER BY start_time DESC,id DESC LIMIT ? OFFSET ?"); args.add(size); args.add((page - 1) * size);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
    public long callCount(long tenant, long member, Integer status) {
        var sql = new StringBuilder("SELECT COUNT(*) FROM guard_voip_call WHERE tenant_id=? AND member_id=?");
        var args = new ArrayList<Object>(); args.add(tenant); args.add(member);
        if (status != null) { sql.append(" AND status=?"); args.add(status); }
        return jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
    }
    /** 管理页分页（租户级；可选状态/方向/设备过滤）。 */
    public List<Map<String, Object>> callAdminPage(long tenant, int page, int size, Integer status, Integer direction, Long hub) {
        page(page, size);
        var sql = new StringBuilder("SELECT * FROM guard_voip_call WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND status=?"); args.add(status); }
        if (direction != null) { sql.append(" AND direction=?"); args.add(direction); }
        if (hub != null) { sql.append(" AND hub_device_id=?"); args.add(hub); }
        sql.append(" ORDER BY start_time DESC,id DESC LIMIT ? OFFSET ?"); args.add(size); args.add((page - 1) * size);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
    public long callAdminCount(long tenant, Integer status, Integer direction, Long hub) {
        var sql = new StringBuilder("SELECT COUNT(*) FROM guard_voip_call WHERE tenant_id=?");
        var args = new ArrayList<Object>(); args.add(tenant);
        if (status != null) { sql.append(" AND status=?"); args.add(status); }
        if (direction != null) { sql.append(" AND direction=?"); args.add(direction); }
        if (hub != null) { sql.append(" AND hub_device_id=?"); args.add(hub); }
        return jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
    }

    private static String cut(String text, int max) {
        if (text == null) return null;
        return text.length() <= max ? text : text.substring(0, max);
    }
}
