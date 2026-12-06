package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 会话注册表单测：绑定/顶替/条件删除/离线下发。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingSessionRegistryTest {

    private final WeisensingSessionRegistry registry = new WeisensingSessionRegistry();

    @Test
    void bindRegistersSession() {
        EmbeddedChannel ch = channel();
        registry.bind(100L, ch);
        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.channel(100L)).isSameAs(ch);
        assertThat(registry.totalRegistrations()).isEqualTo(1);
    }

    @Test
    void rebindClosesOldChannelAndKeepsNew() {
        EmbeddedChannel oldChannel = channel();
        EmbeddedChannel newChannel = channel();
        registry.bind(100L, oldChannel);
        registry.bind(100L, newChannel);
        // 旧连接被顶替关闭，新连接持有会话
        assertThat(oldChannel.isOpen()).isFalse();
        assertThat(registry.channel(100L)).isSameAs(newChannel);
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void unbindDoesNotRemoveReplacedMapping() {
        EmbeddedChannel oldChannel = channel();
        EmbeddedChannel newChannel = channel();
        registry.bind(100L, oldChannel);
        registry.bind(100L, newChannel);
        // 旧连接断开不应删除新会话；返回 false = 调用方不得据此触发下线通知（2026-12-02 修复 A）
        assertThat(registry.unbind(oldChannel)).isFalse();
        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.channel(100L)).isSameAs(newChannel);
        assertThat(registry.unbind(newChannel)).isTrue();
        assertThat(registry.size()).isZero();
        assertThat(registry.channel(100L)).isNull();
    }

    @Test
    void unbindIgnoresUnboundChannel() {
        EmbeddedChannel ch = channel();
        assertThat(registry.unbind(ch)).isFalse(); // 未绑定过，无副作用
        assertThat(registry.size()).isZero();
    }

    @Test
    void bindIgnoresScDriftOnSameChannel() {
        EmbeddedChannel ch = channel();
        registry.bind(100L, ch);
        registry.bind(200L, ch); // 同连接 SC 漂移忽略
        assertThat(ch.attr(WeisensingSessionRegistry.SC_ATTR).get()).isEqualTo(100L);
        assertThat(registry.channel(200L)).isNull();
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void sendReturnsFalseWhenOffline() {
        assertThat(registry.send(999L, new WeisensingFrame(999L, 1L, 0x02, new byte[0]))).isFalse();
    }

    @Test
    void sendWritesToChannel() {
        EmbeddedChannel ch = channel();
        registry.bind(100L, ch);
        WeisensingFrame frame = new WeisensingFrame(100L, 2L, 0x64, new byte[14]);
        assertThat(registry.send(100L, frame)).isTrue();
        assertThat(ch.<WeisensingFrame>readOutbound()).isEqualTo(frame);
    }

    private EmbeddedChannel channel() {
        EmbeddedChannel ch = new EmbeddedChannel();
        ch.attr(WeisensingSessionRegistry.SC_ATTR).set(null); // 初始未绑定
        return ch;
    }
}
