package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import jakarta.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.listener.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.*;
import org.springframework.web.socket.config.annotation.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** [IOT-DEPLOY] Guard-owned authorized local sockets; Redis transient fanout works across
 * IoT/Guard processes. No dependency on IoT server. One-use ticket, no tokens in URLs.
 * Payloads describe received MQTT, not confirmed TD persistence. No health payload logging.
 */
@Configuration(proxyBeanMethods=false)
@EnableWebSocket
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardRealtimeSocket extends TextWebSocketHandler implements WebSocketConfigurer {
 public static final String DATA="iot:registered-device:realtime:v1",ACCESS="guard:realtime:access-changed:v1";
 private final GuardDeviceRepository repo;private final StringRedisTemplate redis;private final long maxSessionMs;
 private record Client(WebSocketSession socket,long since,String identity,Set<Long> devices) {}
 private final Map<String,Client> sockets=new ConcurrentHashMap<>();
 private volatile Set<String> allowed=Set.of();private volatile long loaded;
 private RedisMessageListenerContainer bus;
 private final ExecutorService delivery=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(100),r->{var t=new Thread(r,"guard-realtime");t.setDaemon(true);return t;},new ThreadPoolExecutor.DiscardPolicy());
 // 2026-11-10 session lifetime 5min->30min default (guard.device.ws-max-session-ms, ex-reconnect UX); grant revocation
 // stays on the 5s reconciliation loop, so a longer lifetime does not delay revocation kicks.
 @Autowired public GuardRealtimeSocket(GuardDeviceRepository repo,StringRedisTemplate redis,
  @Value("${guard.device.ws-max-session-ms:1800000}") long maxSessionMs){this.repo=repo;this.redis=redis;this.maxSessionMs=maxSessionMs;}
 // [IOT-DEPLOY] Two public constructors without @Autowired make Spring fall back to a no-arg
 // lookup and fail startup (NoSuchMethodException <init>); @Autowired above pins the wiring one.
 /** Tests and legacy wiring: default 30-minute session lifetime. */
 public GuardRealtimeSocket(GuardDeviceRepository repo,StringRedisTemplate redis){this(repo,redis,1800000);}
 // [IOT-DEPLOY] 2026-11-09 standalone /guard-ws/* prefix, APISIX exclusive route: outside /admin-api and /app-api so
 // tenant/security API filters skip the upgrade (no ignore-urls needed in any host); Spring Security permitAll covers the
 // handshake only. Identity comes solely from the one-use ticket in the first frame, never from headers or URL parameters.
 public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){registry.addHandler(this,"/guard-ws/*").setAllowedOriginPatterns("*");}
 public String ticket(long tenant,long member,long device){return ticket(tenant,member,List.of(device));}
 /** [IOT-DEPLOY] 2026-11-07 home multi-device subscribe: one ticket carries up to 20 authorized devices;
  * every device is access-checked at issue time, re-checked on subscribe, and reconciled every 5s. */
 public String ticket(long tenant,long member,List<Long> devices){
  if(devices==null || devices.isEmpty() || devices.size()>20 || devices.stream().anyMatch(x->x==null||x<=0))
   throw new cn.iocoder.yudao.framework.common.exception.ServiceException(400,"设备列表无效（1~20台）");
  for(long device:devices)repo.access(tenant,member,device);
  String ticket=UUID.randomUUID().toString()+UUID.randomUUID();
  redis.opsForValue().set("guard:realtime:ticket:"+ticket,JsonUtils.toJsonString(Map.of("tenant",tenant,"member",member,"devices",devices)),Duration.ofSeconds(30));return ticket;
 }
 @PostConstruct public void start(){
  refreshAccess();bus=new RedisMessageListenerContainer();bus.setConnectionFactory(Objects.requireNonNull(redis.getConnectionFactory()));
  bus.addMessageListener((m,p)->{String body=new String(m.getBody(),java.nio.charset.StandardCharsets.UTF_8);delivery.execute(()->push(body));},new ChannelTopic(DATA));
  bus.addMessageListener((m,p)->refreshAccess(),new ChannelTopic(ACCESS));bus.afterPropertiesSet();bus.start();
 }
 @Scheduled(fixedDelay=5000) public void refreshAccess(){
  try{var next=new HashSet<String>();for(var row:repo.jdbc.queryForList("SELECT d.tenant_id,d.device_id,m.member_id FROM guard_subject_device d JOIN guard_subject_member m ON m.tenant_id=d.tenant_id AND m.subject_id=d.subject_id WHERE m.enabled=1"))
   next.add(row.get("tenant_id")+":"+row.get("member_id")+":"+row.get("device_id"));
   allowed=Set.copyOf(next);loaded=System.currentTimeMillis();
   // Multi-device clients: drop devices that lost their grant, close only when nothing authorized is left.
   for(var c:sockets.values())if(c.identity()!=null){
    var kept=new HashSet<Long>();for(long device:c.devices())if(allowed.contains(c.identity()+":"+device))kept.add(device);
    if(kept.size()==c.devices().size())continue;
    if(kept.isEmpty()){close(c.socket());continue;}
    sockets.put(c.socket().getId(),new Client(c.socket(),c.since(),c.identity(),Set.copyOf(kept)));
   }
  }catch(Exception failure){loaded=0;}
  for(var c:sockets.values())if((c.identity()==null&&System.currentTimeMillis()-c.since()>10000)||System.currentTimeMillis()-c.since()>maxSessionMs||loaded==0)close(c.socket());
 }
 @Override public void afterConnectionEstablished(WebSocketSession raw)throws Exception{
  if(sockets.size()>=2000){raw.close(CloseStatus.SERVICE_OVERLOAD);return;}
  var socket=new ConcurrentWebSocketSessionDecorator(raw,2000,262144);socket.setTextMessageSizeLimit(4096);
  sockets.put(raw.getId(),new Client(socket,System.currentTimeMillis(),null,Set.of()));
 }
 @Override protected void handleTextMessage(WebSocketSession raw,TextMessage frame)throws Exception{
  var client=sockets.get(raw.getId());if(client==null)return;
  try{
   if(frame.getPayloadLength()>4096)throw new IllegalArgumentException();
   var input=JsonUtils.parseTree(frame.getPayload());
   if("ping".equals(input.path("type").asText())){if(client.identity()!=null)client.socket().sendMessage(new TextMessage("{\"type\":\"pong\"}"));return;}
   if(!"subscribe".equals(input.path("type").asText()))throw new IllegalArgumentException();
   String ticket=input.path("ticket").asText();if(!ticket.matches("[a-f0-9-]{72}"))throw new IllegalArgumentException();
   String body=redis.execute(new DefaultRedisScript<>("local v=redis.call('get',KEYS[1]);if v then redis.call('del',KEYS[1]);end;return v",String.class),List.of("guard:realtime:ticket:"+ticket));
   if(body==null)throw new IllegalArgumentException();var grant=JsonUtils.parseTree(body);
   long tenant=grant.path("tenant").asLong(),member=grant.path("member").asLong();
   var devices=new HashSet<Long>();for(var node:grant.path("devices"))devices.add(node.asLong());
   if(devices.isEmpty())throw new IllegalArgumentException();
   // A fresh ticket on an already-authenticated socket appends devices (home page re-subscribe).
   var merged=new HashSet<>(client.identity()==null?Set.of():client.devices());merged.addAll(devices);
   for(long device:devices)repo.access(tenant,member,device);
   String identity=tenant+":"+member;
   sockets.put(raw.getId(),new Client(client.socket(),client.since(),identity,Set.copyOf(merged)));
   client.socket().sendMessage(new TextMessage("{\"type\":\"subscribed\"}"));
  }catch(Exception invalid){close(client.socket());}
 }
 private void push(String body){
  try{
   if(System.currentTimeMillis()-loaded>10000)return;
   var event=JsonUtils.parseTree(body);String prefix=event.path("tenantId").asLong()+":";
   long device=event.path("deviceId").asLong();
   for(var c:sockets.values())if(c.identity()!=null&&c.devices().contains(device)&&c.identity().startsWith(prefix)&&allowed.contains(c.identity()+":"+device)){
    try{c.socket().sendMessage(new TextMessage("{\"type\":\"device-data\",\"data\":"+body+"}"));}catch(Exception slow){close(c.socket());}
   }
  }catch(Exception invalid){/* A malformed bus event must not stop the subscriber. */}
 }
 private void close(WebSocketSession socket){sockets.remove(socket.getId());try{socket.close(CloseStatus.POLICY_VIOLATION);}catch(Exception ignored){}}
 @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status){sockets.remove(session.getId());}
 @PreDestroy public void stop(){if(bus!=null)try{bus.destroy();}catch(Exception ignored){}delivery.shutdownNow();for(var c:sockets.values())close(c.socket());}
}
