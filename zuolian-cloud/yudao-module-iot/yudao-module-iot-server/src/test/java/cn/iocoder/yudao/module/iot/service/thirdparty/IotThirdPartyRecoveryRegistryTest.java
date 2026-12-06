package cn.iocoder.yudao.module.iot.service.thirdparty;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class IotThirdPartyRecoveryRegistryTest {
    @Test @SuppressWarnings("unchecked") void readinessNeedsGenerationLeaseAndRedisOwner() {
        var registry=new IotThirdPartyRecoveryRegistry();var redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);when(values.get(anyString())).thenReturn("owner");
        ReflectionTestUtils.setField(registry,"redis",redis);
        var callbacks=new AtomicInteger();registry.listen(r -> callbacks.incrementAndGet());
        var ready=new IotThirdPartyRecoveryRegistry.Ready(1L,5L,31L,"a","owner",System.nanoTime()+10000000000L);
        registry.publish(ready);registry.publish(ready);
        assertThat(callbacks).hasValue(1);assertThat(registry.owns(ready)).isTrue();
        when(values.get(anyString())).thenReturn("other");assertThat(registry.owns(ready)).isFalse();
        when(values.get(anyString())).thenReturn("owner");
        var next=new IotThirdPartyRecoveryRegistry.Ready(1L,5L,31L,"b","owner",System.nanoTime()+10000000000L);
        registry.publish(next);assertThat(callbacks).hasValue(2);assertThat(registry.owns(ready)).isFalse();
        registry.publish(new IotThirdPartyRecoveryRegistry.Ready(1L,5L,31L,"b","owner",System.nanoTime()-1));
        assertThat(registry.owns(next)).isFalse();
        registry.invalidate(5L);assertThat(registry.snapshots()).isEmpty();
    }
}
