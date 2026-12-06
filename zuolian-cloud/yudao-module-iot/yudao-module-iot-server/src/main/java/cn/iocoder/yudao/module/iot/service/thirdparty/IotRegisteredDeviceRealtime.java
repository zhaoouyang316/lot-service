package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import jakarta.annotation.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** [IOT-DEPLOY] IoT-owned configured-device snapshot; integrated/standalone identical.
 * Redis Pub/Sub is a transient cross-process transport, not a latest-value cache.
 * Notifications are hints: reload committed DB, never trust message-supplied ownership.
 */
@Component
public class IotRegisteredDeviceRealtime {
 public static final String CHANNEL="iot:registered-device:realtime:v1", CHANGED="iot:registered-device:changed:v1";
 public record Device(long tenant,long connection,String external,long id,long product) {}
 private final IotDeviceMapper devices;private final IotProductMapper products;private final StringRedisTemplate redis;
 /** [IOT-DEPLOY] 2026-11-10 demo MQTT fanout (parallel with Redis; null-safe when constructed in tests). */
 @Resource private EmqxRealtimePublisher emqx;
 /** [IOT-DEPLOY] 2026-11-12 legacy Redis->guard->WebSocket fanout kill-switch (owner=iot-server; modes=integrated,standalone).
 * Default true keeps both deploy modes unchanged; the test env sets false in .iot-local.properties while the
 * mini-program consumes the parallel EMQX channel. Off skips ONLY the Redis publish — EMQX fanout, TD history
 * and the CHANGED snapshot notification continue; the guard subscriber stays subscribed for one-line rollback. */
 @Value("${yudao.iot.realtime.redis-fanout.enabled:true}") private boolean redisFanout=true;
 private final AtomicReference<Map<String,Device>> snapshot=new AtomicReference<>(Map.of());
 private final java.util.concurrent.ScheduledExecutorService reconcile=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"iot-device-snapshot");t.setDaemon(true);return t;});
 private volatile long loadedAt;private RedisMessageListenerContainer notifications;
 public IotRegisteredDeviceRealtime(IotDeviceMapper devices,IotProductMapper products,StringRedisTemplate redis){this.devices=devices;this.products=products;this.redis=redis;}
 private static String key(long tenant,long connection,String external){return tenant+":"+connection+":"+external;}
 @PostConstruct public void start(){
  reload();notifications=new RedisMessageListenerContainer();notifications.setConnectionFactory(Objects.requireNonNull(redis.getConnectionFactory()));
  notifications.addMessageListener((m,p)->reload(),new ChannelTopic(CHANGED));notifications.afterPropertiesSet();notifications.start();reconcile.scheduleWithFixedDelay(this::reload,30,30,java.util.concurrent.TimeUnit.SECONDS);
 }
 public synchronized void reload(){
  try{var next=new HashMap<String,Device>();
   TenantUtils.executeIgnore(()->{for(var d:devices.selectList()){
    if(!Objects.equals(d.getDeviceType(),3))continue;
    var p=products.selectById(d.getProductId());if(p==null||p.getThirdPartyConnectionId()==null)continue;
    String external=d.getExternalDeviceId()==null||d.getExternalDeviceId().isBlank()?d.getDeviceName():d.getExternalDeviceId();
    var entry=new Device(d.getTenantId(),p.getThirdPartyConnectionId(),external,d.getId(),d.getProductId());
    String k=key(entry.tenant(),entry.connection(),external);
    if(next.putIfAbsent(k,entry)!=null)throw new IllegalStateException("Ambiguous supplier device");
   }});snapshot.set(Map.copyOf(next));loadedAt=System.currentTimeMillis();
  }catch(Exception failure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Registered device snapshot reload failed: {}",failure.getClass().getSimpleName());}
 }
 public Device publish(long tenant,long connection,String expected,byte[] bytes){
  if(System.currentTimeMillis()-loadedAt>60000||bytes.length>65536)return null;
  var device=snapshot.get().get(key(tenant,connection,expected));if(device==null)return null;
  var json=JsonUtils.parseTree(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
  if(json==null||!json.isObject()||!expected.equals(json.path("deviceId").asText()))return null;
  var event=new LinkedHashMap<String,Object>();event.put("tenantId",tenant);event.put("connectionId",connection);
  event.put("deviceId",Long.toString(device.id()));event.put("productId",Long.toString(device.product()));
  event.put("supplierDeviceId",expected);event.put("receivedAt",System.currentTimeMillis());event.put("messageId",UUID.randomUUID().toString());event.put("message",json);
  String payload=JsonUtils.toJsonString(event);
  if(redisFanout)try{redis.convertAndSend(CHANNEL,payload);}catch(Exception unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Realtime fanout unavailable; history processing continues");}
  // 2026-11-10 demo MQTT fanout runs in parallel with the Redis channel (EmqxRealtimePublisher cools down on failure).
  if(emqx!=null)emqx.publish(Long.toString(device.id()),payload);
  return device;
 }
 /** [IOT-DEPLOY] 2026-11-14 及时优（jsy）纯新增重载（Q10 授权，原 publish() 不动，IOT-18）。
  * 与 publish() 唯一区别：载荷身份字段校验 deviceSn（及时优）而非 deviceId（中物云）；
  * 名单准入、信封结构、Redis/EMQX fanout 逻辑完全一致，下游小程序按 deviceId 订阅同族 topic。 */
 public Device publishJsy(long tenant,long connection,String expected,byte[] bytes){
  if(System.currentTimeMillis()-loadedAt>60000||bytes.length>65536)return null;
  var device=snapshot.get().get(key(tenant,connection,expected));if(device==null)return null;
  var json=JsonUtils.parseTree(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
  if(json==null||!json.isObject()||!expected.equals(json.path("deviceSn").asText()))return null;
  var event=new LinkedHashMap<String,Object>();event.put("tenantId",tenant);event.put("connectionId",connection);
  event.put("deviceId",Long.toString(device.id()));event.put("productId",Long.toString(device.product()));
  event.put("supplierDeviceId",expected);event.put("receivedAt",System.currentTimeMillis());event.put("messageId",UUID.randomUUID().toString());event.put("message",json);
  String payload=JsonUtils.toJsonString(event);
  if(redisFanout)try{redis.convertAndSend(CHANNEL,payload);}catch(Exception unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Realtime fanout unavailable; history processing continues");}
  if(emqx!=null)emqx.publish(Long.toString(device.id()),payload);
  return device;
 }
 public void changed(){
  Runnable publish=()->{reload();try{redis.convertAndSend(CHANGED,"changed");}catch(Exception failure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Device change notification unavailable; periodic reconciliation retained");}};
  if(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
   org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){public void afterCommit(){publish.run();}});
  else publish.run();
 }
 @PreDestroy public void stop(){reconcile.shutdownNow();if(notifications!=null)try{notifications.destroy();}catch(Exception ignored){}}
}
