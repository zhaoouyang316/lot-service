package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 连接处理器单测：首帧绑定 / 被顶替旧连接断开不通知下线 / 当前会话断开才通知下线
 * （2026-12-02 顶旧连接离线竞态修复 A 的门禁验证）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingServerHandlerTest {

    private static final long SC = 1234567890L;

    private WeisensingSessionRegistry registry;
    private WeisensingSessionListener listener;
    private WeisensingServerHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        registry = new WeisensingSessionRegistry();
        listener = Mockito.mock(WeisensingSessionListener.class);
        handler = new WeisensingServerHandler();
        ObjectProvider<WeisensingFrameConsumer> consumerProvider = Mockito.mock(ObjectProvider.class);
        when(consumerProvider.getIfAvailable()).thenReturn(null); // 仅连接层联调路径（consumer 未装配）
        ObjectProvider<WeisensingSessionListener> listenerProvider = Mockito.mock(ObjectProvider.class);
        when(listenerProvider.getIfAvailable()).thenReturn(listener);
        ReflectionTestUtils.setField(handler, "registry", registry);
        ReflectionTestUtils.setField(handler, "consumer", consumerProvider);
        ReflectionTestUtils.setField(handler, "sessionListener", listenerProvider);
    }

    private static WeisensingFrame frame() {
        return new WeisensingFrame(SC, System.currentTimeMillis() / 1000, 0x03, new byte[0]);
    }

    @Test
    void replacedChannelInactiveDoesNotNotifyOffline() {
        EmbeddedChannel oldChannel = new EmbeddedChannel(handler);
        oldChannel.writeInbound(frame()); // 首帧绑定 SC
        EmbeddedChannel newChannel = new EmbeddedChannel(handler);
        newChannel.writeInbound(frame()); // 顶替：旧连接被 registry.bind 关闭

        assertThat(oldChannel.isOpen()).isFalse();
        // 旧连接断开 ≠ 设备下线：不得触发离线通知（否则异步 OFFLINE 覆盖新连接 ONLINE）
        verify(listener, never()).onSessionClosed(SC);

        newChannel.close(); // 当前会话断开 → 通知下线
        verify(listener, times(1)).onSessionClosed(SC);
    }

    @Test
    void unboundChannelInactiveDoesNotNotifyOffline() {
        EmbeddedChannel ch = new EmbeddedChannel(handler);
        ch.close(); // 从未完成首帧绑定
        verify(listener, never()).onSessionClosed(Mockito.anyLong());
    }
}
