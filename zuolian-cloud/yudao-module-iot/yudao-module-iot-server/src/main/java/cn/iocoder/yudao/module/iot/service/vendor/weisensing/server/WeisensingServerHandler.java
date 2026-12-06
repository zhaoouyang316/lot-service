package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 维森 TCP 连接处理器：首帧绑定 SC、读空闲踢连接、异常关连接（重连自愈，Q7：网络良好 10s 内重连）。
 *
 * <p>无状态可共享单例（@Sharable）；上行帧转交 {@link WeisensingFrameConsumer}、连接断开转交
 * {@link WeisensingSessionListener}（均未装配时仅 debug 日志，便于分阶段联调：先验连接/解码，再接业务分发）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: WeisensingSessionRegistry、可选 WeisensingFrameConsumer / WeisensingSessionListener
 * failure: 解码异常由 Decoder 内部丢弃不炸会话；本层异常关闭连接由设备重连自愈
 * verification: WeisensingCodecTest / WeisensingSessionRegistryTest / WeisensingServerHandlerTest
 */
@Slf4j
@Component
@ChannelHandler.Sharable
public class WeisensingServerHandler extends SimpleChannelInboundHandler<WeisensingFrame> {

    @Resource
    private WeisensingSessionRegistry registry;

    @Resource
    private ObjectProvider<WeisensingFrameConsumer> consumer;

    @Resource
    private ObjectProvider<WeisensingSessionListener> sessionListener;

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        log.debug("[维森连接建立] remote={}", ctx.channel().remoteAddress());
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, WeisensingFrame frame) {
        Channel channel = ctx.channel();
        registry.bind(frame.scCode(), channel);
        WeisensingFrameConsumer sink = consumer.getIfAvailable();
        if (sink != null) {
            sink.accept(channel, frame);
        } else {
            log.debug("[维森上行] {}（consumer 未装配，仅连接层联调）", frame);
        }
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent idle && idle.state() == IdleState.READER_IDLE) {
            Long sc = ctx.channel().attr(WeisensingSessionRegistry.SC_ATTR).get();
            log.info("[维森读空闲超时关闭] sc={} remote={}", sc, ctx.channel().remoteAddress());
            ctx.close();
            return;
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        // 仅当「本连接仍是当前会话」才通知下线：被顶替的旧连接断开不代表设备离线，
        // 否则异步 OFFLINE 可能覆盖新连接的 ONLINE 导致 state 永久卡离线（2026-12-02 竞态修复 A）
        if (!registry.unbind(ctx.channel())) {
            return;
        }
        Long sc = ctx.channel().attr(WeisensingSessionRegistry.SC_ATTR).get();
        if (sc != null) {
            WeisensingSessionListener listener = sessionListener.getIfAvailable();
            if (listener != null) {
                listener.onSessionClosed(sc);
            }
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.warn("[维森连接异常关闭] remote={} type={}",
                ctx.channel().remoteAddress(), cause.getClass().getSimpleName());
        ctx.close(); // 二进制流协议无恢复语义，关连接靠设备重连自愈
    }
}
