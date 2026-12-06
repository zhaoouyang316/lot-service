package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.OTA_DOWNLOAD_TOKEN_INVALID;

/**
 * OTA 下载令牌 Service
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * Redis 键 iot:ota:token:{token} 存储 JSON（deviceId/firmwareId/taskId/tenantId），TTL 默认 24 小时。
 * 令牌有效期内在校验时自动续期（支持 Range 断点续传的多次请求），真正一次性焚毁会破坏续传。
 * 安全边界：测试 EMQX 匿名放行，OTA topic 可被任意订阅，下载侧安全由本令牌保证；
 * 公网上线前必须给 EMQX 配置内置数据库认证（另行任务）。
 *
 * @author 芋道源码
 */
@Service
@Slf4j
public class IotOtaDownloadTokenService {

    private static final String TOKEN_KEY_PREFIX = "iot:ota:token:";

    // [IOT-DEPLOY] Use Boot's string template in both deployments. The generic redisTemplate
    // bean has a different type and serializer.
    @Resource(name = "stringRedisTemplate")
    private StringRedisTemplate redisTemplate;
    @Resource
    private IotOtaProperties properties;

    /**
     * 下载令牌内容
     *
     * @param deviceId   设备编号
     * @param firmwareId 固件编号
     * @param taskId     OTA 任务编号
     * @param tenantId   租户编号（下载端点无租户头，用于恢复租户上下文）
     */
    public record DownloadTokenPayload(Long deviceId, Long firmwareId, Long taskId, Long tenantId) {
    }

    /**
     * 生成下载令牌
     *
     * @param deviceId   设备编号
     * @param firmwareId 固件编号
     * @param taskId     OTA 任务编号
     * @param tenantId   租户编号
     * @return 令牌字符串（32 位随机 hex）
     */
    public String generateToken(Long deviceId, Long firmwareId, Long taskId, Long tenantId) {
        String token = IdUtil.fastSimpleUUID();
        DownloadTokenPayload payload = new DownloadTokenPayload(deviceId, firmwareId, taskId, tenantId);
        redisTemplate.opsForValue().set(buildKey(token), JsonUtils.toJsonString(payload), buildTtl());
        return token;
    }

    /**
     * 校验下载令牌，并刷新有效期
     *
     * @param token 令牌字符串
     * @return 令牌内容
     */
    public DownloadTokenPayload validateToken(String token) {
        if (StrUtil.isBlank(token)) {
            throw exception(OTA_DOWNLOAD_TOKEN_INVALID);
        }
        String payload = redisTemplate.opsForValue().get(buildKey(token));
        if (StrUtil.isBlank(payload)) {
            throw exception(OTA_DOWNLOAD_TOKEN_INVALID);
        }
        // 续期：断点续传期间设备可能多次请求，每次校验刷新 TTL，避免长下载中断后令牌失效
        redisTemplate.expire(buildKey(token), buildTtl());
        return JsonUtils.parseObject(payload, DownloadTokenPayload.class);
    }

    private String buildKey(String token) {
        return TOKEN_KEY_PREFIX + token;
    }

    private Duration buildTtl() {
        Integer hours = properties.getDownload().getTokenTtlHours();
        if (hours == null || hours <= 0) {
            hours = 24;
        }
        return Duration.ofHours(hours);
    }

}
