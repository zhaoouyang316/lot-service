package cn.iocoder.yudao.module.iot.service.ota.android;

import cn.hutool.core.util.IdUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link IotOtaDownloadTokenService} 的单元测试类
 *
 * 覆盖：令牌生成写入 Redis、校验成功与续期、令牌无效/为空抛业务异常、TTL 缺省兜底
 */
public class IotOtaDownloadTokenServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private IotOtaDownloadTokenService tokenService;

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private IotOtaProperties properties;

    @BeforeEach
    public void setUp() {
        properties = new IotOtaProperties();
        ReflectionTestUtils.setField(tokenService, "properties", properties);
        // lenient：blank 拒绝用例不触碰 Redis，共享 stub 不能强制使用
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    public void testGenerateToken_success() {
        // 调用
        String token = tokenService.generateToken(1L, 2L, 3L, 4L);
        // 断言：令牌为 32 位随机 hex
        assertNotNull(token);
        assertEquals(32, token.length());
        // 断言：写入 Redis，key 与 TTL 正确
        verify(valueOperations).set(eq("iot:ota:token:" + token),
                argThat(json -> {
                    IotOtaDownloadTokenService.DownloadTokenPayload payload =
                            JsonUtils.parseObject(json, IotOtaDownloadTokenService.DownloadTokenPayload.class);
                    return payload != null && payload.deviceId().equals(1L) && payload.firmwareId().equals(2L)
                            && payload.taskId().equals(3L) && payload.tenantId().equals(4L);
                }), eq(Duration.ofHours(24)));
    }

    @Test
    public void testValidateToken_success() {
        // 准备参数
        String token = IdUtil.fastSimpleUUID();
        IotOtaDownloadTokenService.DownloadTokenPayload payload =
                new IotOtaDownloadTokenService.DownloadTokenPayload(1L, 2L, 3L, 4L);
        when(valueOperations.get("iot:ota:token:" + token)).thenReturn(JsonUtils.toJsonString(payload));
        // 调用
        IotOtaDownloadTokenService.DownloadTokenPayload result = tokenService.validateToken(token);
        // 断言
        assertEquals(1L, result.deviceId());
        assertEquals(2L, result.firmwareId());
        assertEquals(3L, result.taskId());
        assertEquals(4L, result.tenantId());
        // 断言：续期 TTL
        verify(redisTemplate).expire(eq("iot:ota:token:" + token), eq(Duration.ofHours(24)));
    }

    @Test
    public void testValidateToken_notExists() {
        // 准备参数
        when(valueOperations.get(anyString())).thenReturn(null);
        // 调用，并断言异常
        ServiceException exception = assertThrows(ServiceException.class, () -> tokenService.validateToken("abc"));
        assertEquals(1_050_008_300, exception.getCode());
        // 断言：不续期
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    public void testValidateToken_blank() {
        // 调用，并断言异常：空白令牌直接拒绝，不查 Redis
        ServiceException exception = assertThrows(ServiceException.class, () -> tokenService.validateToken(" "));
        assertEquals(1_050_008_300, exception.getCode());
        verifyNoInteractions(valueOperations);
    }

    @Test
    public void testGenerateToken_ttlFallback() {
        // 准备参数：TTL 配置非法时兜底 24 小时
        properties.getDownload().setTokenTtlHours(0);
        // 调用
        tokenService.generateToken(1L, 2L, 3L, 4L);
        // 断言
        verify(valueOperations).set(anyString(), anyString(), eq(Duration.ofHours(24)));
    }

}
