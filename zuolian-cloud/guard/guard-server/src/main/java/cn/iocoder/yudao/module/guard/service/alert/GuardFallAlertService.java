package cn.iocoder.yudao.module.guard.service.alert;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import jakarta.annotation.Resource;
import java.util.*;

/** [IOT-DEPLOY] Guard fall alert query service. App reads are member-scoped (own recipient rows);
 * admin reads are tenant-level behind guard:fall-alert:query. IoT stays behind its realtime bus only,
 * never IoT tables. Same Guard DB as the callback inbox; standalone topology needs acceptance (IOT-17).
 */
@Service
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardFallAlertService {
    @Resource private GuardFallAlertRepository repo;
    /** App: the member's own fall alerts, newest first. */
    public Map<String,Object> alerts(long tenant,long member,int page,int size) {
        var list=new ArrayList<Map<String,Object>>();
        for(var row:repo.alertPage(tenant,member,page,size)) list.add(view(row));
        return Map.of("list",list,"total",repo.alertCount(tenant,member));
    }
    /** App: single alert detail (ownership enforced in the repository). */
    public Map<String,Object> alert(long tenant,long member,String id) { return view(repo.alert(tenant,member,id)); }
    /** App: mark one alert read; idempotent and owner-scoped. */
    public boolean markRead(long tenant,long member,String id) { return repo.markRead(tenant,member,id); }
    /** Admin: tenant-level alert page with optional device/member filters. */
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:fall-alert:query')")
    public Map<String,Object> adminAlerts(long tenant,int page,int size,Long device,Long member,
            String alertType,String handleStatus) {
        var list=new ArrayList<Map<String,Object>>();
        for(var row:repo.adminPage(tenant,page,size,device,member,alertType,handleStatus)) list.add(adminView(row));
        return Map.of("list",list,"total",repo.adminCount(tenant,device,member,alertType,handleStatus));
    }
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:fall-alert:query')")
    public Map<String,Object> adminAlert(long tenant,String id) { return adminView(repo.adminAlert(tenant,id)); }
    /** Admin handle (04 §7.3 一期人工处理)：CONFIRMED 已确认 / FALSE_ALARM 误报；重复处理覆盖更新。 */
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:fall-alert:handle')")
    public Map<String,Object> handleAlert(long tenant,String id,String handleStatus,String handlerId,String remark) {
        if(!Set.of("CONFIRMED","FALSE_ALARM").contains(handleStatus)) throw new ServiceException(400,"处理状态无效");
        if(handlerId==null || handlerId.isBlank()) throw new ServiceException(400,"处理人不能为空");
        String remarkText=remark==null?"":remark.trim();
        if(remarkText.length()>256) throw new ServiceException(400,"处理备注过长");
        return adminView(repo.handle(tenant,id,handleStatus,"ADMIN",handlerId,remarkText));
    }
    /** Frontend view: camelCase ids, epoch millis, parsed alarm snapshot.
     * id 一律取 alert_id 业务键（H2 的 a.* + AS id 别名与自增主键重名行为与 MySQL 不同，不依赖别名）。 */
    static Map<String,Object> view(Map<String,Object> row) {
        var result=new LinkedHashMap<String,Object>();
        result.put("id",row.get("alert_id"));
        result.put("deviceId",row.get("device_id").toString());
        result.put("subjectId",row.get("subject_id"));
        result.put("memberId",row.get("member_id"));
        result.put("imei",row.get("imei"));
        result.put("alertType",row.get("alert_type")==null?"FALL":row.get("alert_type").toString());
        result.put("fallStatus",row.get("fall_status"));
        result.put("alarm",parseAlarm(row.get("alarm_data")));
        result.put("receivedAt",toEpochMilli(row.get("received_at")));
        result.put("notifyStatus",row.get("notify_status"));
        result.put("readStatus",row.get("read_status"));
        result.put("handleStatus",row.get("handle_status")==null?"UNHANDLED":row.get("handle_status").toString());
        result.put("handlerType",row.get("handler_type"));
        result.put("handlerId",row.get("handler_id"));
        result.put("handleTime",toEpochMilli(row.get("handle_time")));
        result.put("handleRemark",row.get("handle_remark"));
        result.put("createTime",toEpochMilli(row.get("create_time")));
        return result;
    }
    /** Admin view additionally exposes the dedup event id and push diagnostics. */
    static Map<String,Object> adminView(Map<String,Object> row) {
        var result=view(row);
        result.put("eventId",row.get("event_id"));
        result.put("attemptCount",row.get("attempt_count"));
        result.put("lastError",row.get("last_error"));
        return result;
    }
    private static Map<String,Object> parseAlarm(Object value) {
        if(value==null) return Map.of();
        try { return JsonUtils.parseMap(value.toString()); }
        catch(Exception malformed) { return Map.of(); }
    }
    /** MySQL 8.x driver reads DATETIME as LocalDateTime via queryForList; unify to epoch millis. */
    private static Long toEpochMilli(Object value) {
        if(value==null) return null;
        if(value instanceof java.time.LocalDateTime ldt) return ldt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        if(value instanceof Date d) return d.getTime();
        if(value instanceof java.time.Instant i) return i.toEpochMilli();
        throw new ServiceException(500,"未知的时间类型: "+value.getClass().getName());
    }
}
