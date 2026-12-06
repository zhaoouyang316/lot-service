package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

/**
 * 维森会话断开监听（ServerHandler → Dispatcher 的离线通知缝隙）。
 *
 * <p>仅对已完成首帧 SC 绑定、且断开时仍是当前会话的连接触发（被顶替的旧连接不触发，
 * 见 {@link WeisensingServerHandler#channelInactive}）；实现方据此发设备下线消息
 * （thing.state.update OFFLINE）。实现方发布前须复查会话是否已有活跃新连接
 * （设备可能 10s 内重连，Q7），防止异步下线覆盖新会话上线（2026-12-02 竞态修复）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 */
public interface WeisensingSessionListener {

    /**
     * 已绑定 SC 的连接断开（在 Netty IO 线程调用，实现方须自行决定是否转业务线程池）。
     *
     * @param sc 断开连接绑定的设备 SC
     */
    void onSessionClosed(long sc);
}
