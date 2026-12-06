package cn.iocoder.yudao.module.im.service.rtc;

import cn.hutool.jwt.JWT;
import cn.hutool.jwt.signers.JWTSignerUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.im.framework.config.ImProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 临时 WebView 互通验证。独立于既有 IM 来电/好友信令；会员主动建房，管理员凭通话码加入。
 * 状态在 Redis，聚合/独立 IM 共用实现；票据一次性且只授权一个房间，登录 token 不进入 H5。
 * 不涉及 IoT、设备指令及业务报告。正式业务仍需好友授权、振铃、拒接和持久化通话记录。
 */
@Service
public class ImH5CallTestService {
    private static final Duration ROOM_TTL = Duration.ofMinutes(10);
    private static final Duration TICKET_TTL = Duration.ofMinutes(2);
    private static final String PREFIX = "im:rtc:h5-test:";
    private static final DefaultRedisScript<String> TAKE = new DefaultRedisScript<>(
            "local v=redis.call('GET',KEYS[1]); if v then redis.call('DEL',KEYS[1]); end; return v", String.class);
    private final StringRedisTemplate redis;
    private final ImProperties properties;

    public ImH5CallTestService(StringRedisTemplate redis, ImProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public record Launch(String roomCode, String launchUrl, long expiresAt) {}
    public record Connection(String roomCode, String livekitUrl, String token, long expiresAt) {}

    public Launch create(long tenant, long member) {
        checkEnabled();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(PREFIX + "rate:" + tenant + ":" + member,
                "1", Duration.ofSeconds(30)))) {
            throw new ServiceException(429, "请勿重复发起通话，30秒后可重试");
        }
        String code = random();
        long expires = Instant.now().plus(ROOM_TTL).getEpochSecond();
        redis.opsForValue().set(PREFIX + "room:" + code, tenant + ":" + member + ":" + expires, ROOM_TTL);
        return launch(code, "member-" + tenant + "-" + member, expires);
    }

    public Launch join(long tenant, long admin, String code) {
        checkEnabled();
        checkCode(code);
        String value = redis.opsForValue().get(PREFIX + "room:" + code);
        if (value == null) throw new ServiceException(404, "通话不存在或已过期，请重新发起");
        String[] room = value.split(":");
        if (!room[0].equals(String.valueOf(tenant))) throw new ServiceException(403, "无权加入此通话");
        long expires = Long.parseLong(room[2]);
        if (expires <= Instant.now().getEpochSecond()) throw new ServiceException(410, "通话已过期");
        String identity = "admin-" + tenant + "-" + admin;
        String key = PREFIX + "admin:" + code;
        boolean claimed = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, identity,
                Duration.ofSeconds(expires - Instant.now().getEpochSecond())));
        if (!claimed && !identity.equals(redis.opsForValue().get(key))) {
            throw new ServiceException(409, "已有其他管理员加入此测试通话");
        }
        return launch(code, identity, expires);
    }

    public Connection redeem(String ticket) {
        checkEnabled();
        checkCode(ticket);
        String value = redis.execute(TAKE, List.of(PREFIX + "ticket:" + ticket));
        if (value == null) throw new ServiceException(410, "通话凭证已使用或过期，请返回重新发起");
        String[] data = value.split(":");
        String code = data[0];
        long expires = Long.parseLong(data[2]);
        if (redis.opsForValue().get(PREFIX + "room:" + code) == null || expires <= Instant.now().getEpochSecond()) {
            throw new ServiceException(410, "通话已过期");
        }
        var cfg = properties.getRtc();
        String token = JWT.create().setIssuer(cfg.getApiKey()).setSubject(data[1])
                .setNotBefore(new Date()) .setExpiresAt(new Date(expires * 1000))
                .setPayload("name", data[1].startsWith("member-") ? "小程序用户" : "后台接听端")
                .setPayload("video", Map.of("roomJoin", true, "room", "guard-h5-test-" + code,
                        "canPublish", true, "canSubscribe", true, "canPublishData", false,
                        "canPublishSources", List.of("microphone")))
                .setSigner(JWTSignerUtil.hs256(cfg.getApiSecret().getBytes(StandardCharsets.UTF_8))).sign();
        return new Connection(code, cfg.getLivekitUrl(), token, expires);
    }

    private Launch launch(String code, String identity, long expires) {
        String ticket = random();
        redis.opsForValue().set(PREFIX + "ticket:" + ticket, code + ":" + identity + ":" + expires, TICKET_TTL);
        // Fragment 不进入 HTTP 请求路径、Referer 和网关 access log；H5 兑换后立即清除。
        return new Launch(code, properties.getRtc().getH5TestUrl() + "#ticket=" + ticket, expires);
    }

    private void checkEnabled() {
        var cfg = properties.getRtc();
        if (!cfg.isEnabled() || !cfg.isH5TestEnabled()) throw new ServiceException(503, "H5通话测试尚未开启");
        if (cfg.getLivekitUrl() == null || !cfg.getLivekitUrl().startsWith("wss://")) {
            throw new ServiceException(503, "请先配置公网HTTPS/WSS的LiveKit服务");
        }
        if (cfg.getH5TestUrl() == null || !cfg.getH5TestUrl().startsWith("https://") || cfg.getH5TestUrl().contains("#")) {
            throw new ServiceException(503, "请先配置HTTPS的H5通话页面");
        }
    }

    private static void checkCode(String value) {
        if (value == null || !value.matches("[a-f0-9]{32}")) throw new ServiceException(400, "通话凭证格式不正确");
    }
    private static String random() { return UUID.randomUUID().toString().replace("-", ""); }
}
