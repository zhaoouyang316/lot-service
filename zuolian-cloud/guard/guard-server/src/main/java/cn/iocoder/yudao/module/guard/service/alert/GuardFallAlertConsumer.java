package cn.iocoder.yudao.module.guard.service.alert;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import jakarta.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** [IOT-DEPLOY] Guard-owned fall alert consumer; subscribes the same IoT realtime bus as
 * GuardRealtimeSocket (additive, no change to the socket). Filters message.type=alarm with a
 * supported alertType (FALL/HEARTBEAT/HELP, 2026-11-24 三源泛化：跌倒/呼救 0→1、心跳 1→0 跳变，
 * IoT 采集器按厂商协议 V1.3「状态变化上报」判定)，expands device->subject->enabled members and
 * persists one row per recipient (alert_type 区分), idempotent by (event_id, member_id) so Redis
 * Pub/Sub multi-instance redelivery converges. Never reads IoT tables.
 * Persistence uses CallerRunsPolicy (backpressure, no alert dropped) unlike the socket's transient
 * DiscardPolicy. Requires Guard DB; real standalone topology still needs acceptance (IOT-17).
 */
@Component
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardFallAlertConsumer {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(GuardFallAlertConsumer.class);
    /** Same realtime channel as GuardRealtimeSocket.DATA / IoT YunfanRealtimePublisher.CHANNEL (A scheme). */
    public static final String DATA="iot:registered-device:realtime:v1";
    private final GuardFallAlertRepository repo;private final StringRedisTemplate redis;
    private RedisMessageListenerContainer bus;
    // Bounded persistence pool; CallerRunsPolicy applies backpressure instead of dropping alerts.
    private final ExecutorService persist=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(200),r->{var t=new Thread(r,"guard-fall-alert");t.setDaemon(true);return t;},new ThreadPoolExecutor.CallerRunsPolicy());
    public GuardFallAlertConsumer(GuardFallAlertRepository repo,StringRedisTemplate redis){this.repo=repo;this.redis=redis;}
    @PostConstruct public void start(){
        bus=new RedisMessageListenerContainer();bus.setConnectionFactory(Objects.requireNonNull(redis.getConnectionFactory()));
        bus.addMessageListener((m,p)->{String body=new String(m.getBody(),StandardCharsets.UTF_8);persist.execute(()->consume(body));},new ChannelTopic(DATA));
        bus.afterPropertiesSet();bus.start();
    }
    /** Parse one realtime event; only alarm frames with a supported alertType are persisted. Malformed events never stop the bus. */
    void consume(String body){
        try{
            var event=JsonUtils.parseTree(body);
            var message=event.path("message");
            if(!"alarm".equals(message.path("type").asText())) return;
            // 三源分型（2026-11-24）：FALL/HEARTBEAT/HELP；旧帧无 alertType 时按 fallStatus=1 兜底为 FALL。
            String alertType=message.path("alertType").asText("FALL");
            if(!Set.of("FALL","HEARTBEAT","HELP").contains(alertType)) return;
            if("FALL".equals(alertType) && message.path("fallStatus").asInt(0)!=1) return;
            long tenant=event.path("tenantId").asLong();
            long device=Long.parseLong(event.path("deviceId").asText());
            String eventId=event.path("messageId").asText();
            String imei=event.path("supplierDeviceId").asText();
            long receivedAt=event.path("receivedAt").asLong(System.currentTimeMillis());
            if(tenant<=0 || eventId.isBlank()) return;
            String alarmData=message.toString();
            int fallStatus=message.path("fallStatus").asInt(0);
            var recipients=repo.recipients(tenant,device);
            int saved=0;
            for(var r:recipients){
                String subject=r.get("subject_id").toString();long member=((Number)r.get("member_id")).longValue();
                if(repo.saveAlert(tenant,eventId,device,subject,member,imei,alertType,fallStatus,alarmData,receivedAt)) saved++;
            }
            if(saved>0) LOG.info("[guard告警落库] device={} type={} eventId={} recipients={} saved={}",device,alertType,eventId,recipients.size(),saved);
        }catch(Exception invalid){
            // A malformed or unpersistable event must not stop the subscriber; TD history remains the source of truth.
            LOG.warn("[guard告警消费失败] {}（不阻断实时总线）",invalid.getClass().getSimpleName());
        }
    }
    @PreDestroy public void stop(){if(bus!=null)try{bus.destroy();}catch(Exception ignored){}persist.shutdownNow();}
}
