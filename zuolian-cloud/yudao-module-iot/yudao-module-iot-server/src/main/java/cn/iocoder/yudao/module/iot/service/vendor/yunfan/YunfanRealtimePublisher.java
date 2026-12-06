package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.service.thirdparty.EmqxRealtimePublisher;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 云帆实时事件发布器（A 方案，05 §3.3）：event JSON 外层与中物云/维森链路同构（guard 零改动消费），
 * 双发 Redis 频道 iot:registered-device:realtime:v1 + EMQX 共享 topic guard/realtime/v1/{deviceId}.
 *
 * <p>镜像 {@code WeisensingRealtimePublisher}，复用同一 Redis 频道与 {@link EmqxRealtimePublisher}
 * （A 方案共享 topic，guard 按设备授权 WebSocket 推小程序）；connectionId 恒 0（云帆 deviceType=0 直连，
 * 无三方连接记录）；supplierDeviceId=IMEI。云帆为 MQTT 报文无 cmd 十六进制，故 message 仅含 type + 业务字段.
 *
 * <p>与 IotRegisteredDeviceRealtime 的边界：该类快照按三方 connectionId 组织、云帆产品无三方连接不在其内——
 * 云帆自带 identity（registry 快照），仅复用同一 Redis 频道与 EMQX 发布器。外层字段语义对齐.
 *
 * <p>Redis 发布失败仅 WARN 不阻断上行处理链；EMQX 失败由发布器内部冷却（均 best-effort，TD 历史为准）.
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: StringRedisTemplate（Redis Pub/Sub）、EmqxRealtimePublisher（EMQX 共享 topic）
 * config: yudao.iot.realtime.redis-fanout.enabled（全局 Redis 双发 kill-switch，与中物云/维森链路同闸）
 * state: 无（瞬时事件，Redis Pub/Sub best-effort，TD 历史为准，IOT-11 跨进程总线）
 * idempotency: 瞬时事件无幂等语义
 * failure: Redis 不可用仅 WARN；EMQX 失败由发布器内部冷却（均不阻断上行处理链）
 * verification: YunfanRealtimePublisherTest（外层同构/双发/失败不阻断）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Component
public class YunfanRealtimePublisher {

    /** 复用 IotRegisteredDeviceRealtime 的实时频道常量（guard 订阅零改动，A 方案）. */
    public static final String CHANNEL = "iot:registered-device:realtime:v1";

    @Resource
    private StringRedisTemplate redis;
    @Resource
    private EmqxRealtimePublisher emqx;

    /** 全局 Redis 双发 kill-switch（与中物云/维森链路同闸：关闭仅跳过 Redis，EMQX 继续）. */
    @Value("${yudao.iot.realtime.redis-fanout.enabled:true}")
    private boolean redisFanout = true;

    /**
     * 组装并双发一条实时事件（外层同构，A 方案共享 topic）.
     *
     * @param identity 设备身份（registry 快照）
     * @param type     message.type：signs（体征）/ alarm（跌倒告警）/ state（上下线）
     * @param message  业务字段（不含 type，本方法补齐；云帆 MQTT 无 cmd）
     */
    public void publish(YunfanDeviceRegistry.DeviceIdentity identity, String type, Map<String, Object> message) {
        try {
            Map<String, Object> body = new LinkedHashMap<>(message == null ? Map.of() : message);
            body.put("type", type);

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("tenantId", identity.tenantId());
            event.put("connectionId", 0); // 云帆 deviceType=0 直连，无三方连接（A 方案外层同构占位）
            event.put("deviceId", String.valueOf(identity.deviceId()));
            event.put("productId", String.valueOf(identity.productId()));
            event.put("supplierDeviceId", identity.imei());
            event.put("receivedAt", System.currentTimeMillis());
            event.put("messageId", UUID.randomUUID().toString());
            event.put("message", body);
            String payload = JsonUtils.toJsonString(event);

            if (redisFanout) {
                try {
                    redis.convertAndSend(CHANNEL, payload);
                } catch (Exception unavailable) {
                    log.warn("[云帆实时Redis发布失败] deviceId={}（不阻断上行处理）", identity.deviceId());
                }
            }
            if (emqx != null) {
                emqx.publish(String.valueOf(identity.deviceId()), payload);
            }
        } catch (Exception e) {
            // 兜底：实时链路任何异常都不阻断主处理链
            log.error("[云帆实时事件组装失败] deviceId={} type={}", identity.deviceId(), type, e);
        }
    }
}