package cn.iocoder.yudao.module.iot.service.vendor.weisensing.server;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 维森设备会话注册表：SC ↔ Channel（进程内存，单实例 TCP 服务器持有，§5.1）。
 *
 * <p>设备重连时新连接顶旧连接（协议无多路语义）；断开清理按「映射仍是本 Channel」条件删除，
 * 防止把顶替后的新会话误删。命令下发经 {@link #send(long, WeisensingFrame)} 定向回写。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * state: 进程内存（TCP 单实例持有；多实例需跨进程路由，当前设计不含此项，见设计文档 §11.1）
 * idempotency: 重复注册同一 Channel 幂等
 * failure: Channel 已失效时 send 返回 false，由命令层按超时/重试策略处理
 * verification: WeisensingSessionRegistryTest
 */
@Slf4j
@Component
public class WeisensingSessionRegistry {

    /** 连接绑定的 SC 属性（首帧后写入）。 */
    public static final AttributeKey<Long> SC_ATTR = AttributeKey.valueOf("weisensing.sc");

    private final Map<Long, Channel> sessions = new ConcurrentHashMap<>();
    private final AtomicLong totalRegistrations = new AtomicLong();

    /** 首帧绑定 SC（每连接仅一次；设备侧 SC 不变，重绑视为异常忽略）。 */
    public void bind(long sc, Channel channel) {
        Long bound = channel.attr(SC_ATTR).get();
        if (bound != null) {
            if (bound != sc) {
                log.warn("[维森连接SC漂移忽略] bound={} incoming={} remote={}", bound, sc, channel.remoteAddress());
            }
            return;
        }
        channel.attr(SC_ATTR).set(sc);
        Channel previous = sessions.put(sc, channel);
        totalRegistrations.incrementAndGet();
        if (previous == null) {
            log.info("[维森设备接入] sc={} remote={}", sc, channel.remoteAddress());
        } else if (previous != channel) {
            log.info("[维森设备重连顶旧连接] sc={} old={}", sc, previous.remoteAddress());
            previous.close();
        }
    }

    /**
     * 连接断开清理：仅当映射仍指向本 Channel 时删除。
     *
     * @return 是否真正删除；false = 从未绑定或已被新连接顶替——调用方不得据此触发设备下线通知
     *         （会话仍在新连接上存活；2026-12-02 顶旧连接离线竞态修复 A）
     */
    public boolean unbind(Channel channel) {
        Long sc = channel.attr(SC_ATTR).get();
        if (sc == null) {
            return false; // 从未完成首帧绑定
        }
        boolean removed = sessions.remove(sc, channel);
        if (removed) {
            log.info("[维森设备断开] sc={} remote={}", sc, channel.remoteAddress());
        }
        return removed;
    }

    /** 当前在线会话数。 */
    public int size() {
        return sessions.size();
    }

    /** 当前在线 SC 集合快照（Admin「在线设备」/分页在线列装配，§8.1）。 */
    public Set<Long> onlineScs() {
        return Set.copyOf(sessions.keySet());
    }

    /** 累计接入次数（含重连，监控用）。 */
    public long totalRegistrations() {
        return totalRegistrations.get();
    }

    /** 查询 SC 当前连接（离线返回 null）。 */
    public Channel channel(long sc) {
        return sessions.get(sc);
    }

    /** 定向下发一帧；设备离线/连接失效返回 false。 */
    public boolean send(long sc, WeisensingFrame frame) {
        Channel channel = sessions.get(sc);
        if (channel == null || !channel.isActive()) {
            return false;
        }
        channel.writeAndFlush(frame);
        return true;
    }
}
