package cn.iocoder.yudao.module.iot.service.thirdparty;

import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * Local subscription generation is only a readiness hint; shared Redis lease remains authoritative.
 * No secrets in snapshots. Collector publishes only after SUBACK and draining its queue.
 * Scheduler callbacks only enqueue work; no HTTP on the collector thread.
 */
@Component
public class IotThirdPartyRecoveryRegistry {
    public record Ready(Long tenantId, Long connectionId, Long productId,
                        String generation, String owner, long leaseDeadlineNanos) {}
    @Resource private StringRedisTemplate redis;
    private final Map<Long, Ready> ready = new ConcurrentHashMap<>();
    private volatile Consumer<Ready> listener;

    public void publish(Ready value) {
        Ready previous = ready.put(value.connectionId(), value);
        Consumer<Ready> callback = listener;
        if (callback != null && (previous == null || !previous.generation().equals(value.generation())))
            callback.accept(value);
    }
    public void invalidate(Long connectionId) { ready.remove(connectionId); }
    public List<Ready> snapshots() { return List.copyOf(ready.values()); }
    public void listen(Consumer<Ready> callback) { listener = callback; }
    public boolean owns(Ready expected) {
        Ready current = ready.get(expected.connectionId());
        return current != null && Objects.equals(current.generation(), expected.generation())
                && Objects.equals(current.tenantId(), expected.tenantId())
                && Objects.equals(current.productId(), expected.productId())
                && Objects.equals(current.owner(), expected.owner())
                && System.nanoTime() < current.leaseDeadlineNanos()
                && current.owner().equals(redis.opsForValue().get("iot:third-party:lease:" + current.connectionId()));
    }
}
