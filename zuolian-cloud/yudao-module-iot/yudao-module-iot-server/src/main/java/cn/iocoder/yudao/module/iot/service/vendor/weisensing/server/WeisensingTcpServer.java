package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrameDecoder;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrameEncoder;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.timeout.IdleStateHandler;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * 维森感知私有协议 TCP 服务器（默认端口 48092，§10；设备直连不经 APISIX，D11）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * config: yudao.iot.weisensing.server.enabled/port/read-idle-seconds
 * idempotency: 端口绑定失败（如独立模式实例已持有 48092）降级为 warn 日志、本进程不监听，
 *              不阻断宿主进程（IOT-01 集成模式；IOT-13 单一执行权——单实例持有）
 * failure: 绑定失败后须重启进程恢复监听；运行期断连由设备 10s 级重连自愈（Q7）
 * state: 会话表进程内存（WeisensingSessionRegistry）；跨进程设备路由不在本期范围
 * verification: 待独立/集成双模式启动验收（见设计文档 §15 M1 验收清单）
 */
@Slf4j
@Component
public class WeisensingTcpServer implements SmartLifecycle {

    @Resource
    private WeisensingServerHandler serverHandler;

    @Value("${yudao.iot.weisensing.server.enabled:true}")
    private boolean enabled = true;
    @Value("${yudao.iot.weisensing.server.port:48092}")
    private int port = 48092;
    /** 读空闲秒数：超过则关闭连接（心跳保活；设备网络良好时 10s 内重连，Q7）。 */
    @Value("${yudao.iot.weisensing.server.read-idle-seconds:300}")
    private int readIdleSeconds = 300;

    private volatile boolean running;
    private EventLoopGroup boss;
    private EventLoopGroup workers;
    private Channel serverChannel;

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return enabled;
    }

    @Override
    public int getPhase() {
        return 2; // 晚于内部调度组件启动、早于其停止
    }

    @Override
    public synchronized void start() {
        if (running || !enabled) {
            return;
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("维森TCP端口配置无效: " + port);
        }
        boss = new NioEventLoopGroup(1, (ThreadFactory) r -> daemon(r, "weisensing-tcp-boss"));
        workers = new NioEventLoopGroup(0, (ThreadFactory) r -> daemon(r, "weisensing-tcp-worker"));
        ServerBootstrap bootstrap = new ServerBootstrap()
                .group(boss, workers)
                .channel(NioServerSocketChannel.class)
                .childOption(ChannelOption.TCP_NODELAY, true) // 小帧低延迟
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childHandler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel ch) {
                        ch.pipeline().addLast(
                                new WeisensingFrameDecoder(),
                                new WeisensingFrameEncoder(),
                                new IdleStateHandler(readIdleSeconds, 0, 0),
                                serverHandler);
                    }
                });
        try {
            serverChannel = bootstrap.bind(port).sync().channel();
            running = true;
            log.info("[维森TCP服务器启动] port={} readIdle={}s，等待设备连接（出厂预烧域名+48092，Q13）", port, readIdleSeconds);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            shutdownGroups();
            throw new IllegalStateException("维森TCP服务器绑定被中断 port=" + port, e);
        } catch (Exception e) {
            // IOT-01/IOT-13：端口被占（另一模式实例已持有）时降级，不阻断宿主
            shutdownGroups();
            log.warn("[维森TCP服务器启动失败] port={}，本进程不监听维森设备连接 type={}",
                    port, e.getClass().getSimpleName());
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (serverChannel != null) {
            serverChannel.close();
        }
        shutdownGroups();
        log.info("[维森TCP服务器停止] port={}", port);
    }

    private void shutdownGroups() {
        if (boss != null) {
            boss.shutdownGracefully(1, 5, TimeUnit.SECONDS);
        }
        if (workers != null) {
            workers.shutdownGracefully(1, 5, TimeUnit.SECONDS);
        }
        boss = null;
        workers = null;
        serverChannel = null;
    }

    private Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(null, runnable, name, 0, false);
        thread.setDaemon(true);
        return thread;
    }
}
