package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.service.thirdparty.EmqxRealtimePublisher;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 维森实时事件发布器（§5.4）：event JSON 外层与中物云链路同构（guard 零改动消费），双发
 * Redis 频道 iot:registered-device:realtime:v1 + EMQX 演示通道（topic guard/realtime/v1/{deviceId}）。
 *
 * <p>与 IotRegisteredDeviceRealtime 的边界：该类快照按三方 connectionId 组织、维森产品
 * thirdPartyConnectionId 保持 NULL（§7.6）不在其内——维森自带 identity（registry 快照），仅复用
 * 同一 Redis 频道与 EMQX 发布器。外层字段语义对齐（connectionId 恒 0：维森无三方连接）。
 *
 * <p>本期无 EMQX 认证/ACL（D6）；Redis 发布失败仅 WARN 不阻断（§5.4）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: StringRedisTemplate（Redis Pub/Sub）、EmqxRealtimePublisher（EMQX 演示通道）
 * config: yudao.iot.realtime.redis-fanout.enabled（全局 Redis 双发 kill-switch，与中物云链路同闸）
 * idempotency: 瞬时事件无幂等语义（Redis Pub/Sub best-effort，TD 历史为准）
 * failure: Redis 不可用仅 WARN；EMQX 失败由发布器内部冷却（均不阻断上行处理链）
 * verification: WeisensingRealtimePublisherTest / WeisensingUpstreamDispatcherTest（发布委托）
 */
@Slf4j
@Component
public class WeisensingRealtimePublisher {

    /** 复用 IotRegisteredDeviceRealtime 的实时频道常量（guard 订阅零改动）。 */
    public static final String CHANNEL = "iot:registered-device:realtime:v1";

    @Resource
    private StringRedisTemplate redis;
    @Resource
    private EmqxRealtimePublisher emqx;

    /** 全局 Redis 双发 kill-switch（与中物云链路同闸：关闭仅跳过 Redis，EMQX 继续）。 */
    @Value("${yudao.iot.realtime.redis-fanout.enabled:true}")
    private boolean redisFanout = true;

    /**
     * 组装并双发一条实时事件（§5.4 外层同构）。
     *
     * @param identity 设备身份（registry 快照）
     * @param type     message.type：signs / onbed / alarm / heartbeat
     * @param message  业务字段（不含 type/cmd，本方法补齐；cmd 为协议命令码十六进制串）
     */
    public void publish(WeisensingDeviceRegistry.DeviceIdentity identity, String type, String cmd,
                        Map<String, Object> message) {
        try {
            Map<String, Object> body = new LinkedHashMap<>(message == null ? Map.of() : message);
            body.put("type", type);
            body.put("cmd", cmd);

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("tenantId", identity.tenantId());
            event.put("connectionId", 0); // 维森无三方连接（§7.6），外层同构占位
            event.put("deviceId", String.valueOf(identity.deviceId()));
            event.put("productId", String.valueOf(identity.productId()));
            event.put("supplierDeviceId", identity.scCode());
            event.put("receivedAt", System.currentTimeMillis());
            event.put("messageId", UUID.randomUUID().toString());
            event.put("message", body);
            String payload = JsonUtils.toJsonString(event);

            if (redisFanout) {
                try {
                    redis.convertAndSend(CHANNEL, payload);
                } catch (Exception unavailable) {
                    log.warn("[维森实时Redis发布失败] deviceId={}（不阻断上行处理，§5.4）", identity.deviceId());
                }
            }
            if (emqx != null) {
                emqx.publish(String.valueOf(identity.deviceId()), payload);
            }
        } catch (Exception e) {
            // 兜底：实时链路任何异常都不阻断主处理链
            log.error("[维森实时事件组装失败] deviceId={} type={}", identity.deviceId(), type, e);
        }
    }
}
