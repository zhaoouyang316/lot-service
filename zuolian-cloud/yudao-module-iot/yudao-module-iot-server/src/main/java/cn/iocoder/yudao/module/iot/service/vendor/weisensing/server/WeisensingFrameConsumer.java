package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import io.netty.channel.Channel;

/**
 * 维森上行帧消费接口（ServerHandler → Dispatcher 的装配缝隙）。
 *
 * <p>实现方为上行分发器（§5.4），按命令码路由到各处理器；未装配实现时 ServerHandler 仅记录 debug 日志，
 * TCP 连接与会话管理不受影响。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
public interface WeisensingFrameConsumer {

    /**
     * 消费一帧上行数据（在 Netty IO 线程调用，实现方须自行决定是否转业务线程池）。
     *
     * @param channel 设备连接（可回写下行帧）
     * @param frame   已解码的上行帧
     */
    void accept(Channel channel, WeisensingFrame frame);
}
