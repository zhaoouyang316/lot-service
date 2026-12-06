package cn.iocoder.yudao.module.im.service.rtc;

import cn.hutool.jwt.JWT;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.im.framework.config.ImProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImH5CallTestServiceTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final Map<String, String> data = new HashMap<>();
    private final ImProperties properties = new ImProperties();
    private ImH5CallTestService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        properties.getRtc().setH5TestEnabled(true);
        properties.getRtc().setLivekitUrl("wss://rtc.example.com");
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(c -> data.get(c.getArgument(0)));
        doAnswer(c -> { data.put(c.getArgument(0), c.getArgument(1)); return null; })
                .when(values).set(anyString(), anyString(), any(Duration.class));
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenAnswer(c -> data.putIfAbsent(c.getArgument(0), c.getArgument(1)) == null);
        when(redis.execute(any(RedisScript.class), anyList())).thenAnswer(c -> {
            List<String> keys = c.getArgument(1);
            return data.remove(keys.get(0));
        });
        service = new ImH5CallTestService(redis, properties);
    }

    private String ticket(ImH5CallTestService.Launch launch) {
        return launch.launchUrl().split("#ticket=")[1];
    }

    @Test void memberAndAdminJoinSameRoomWithDistinctIdentitiesAndAudioOnlyGrants() {
        var member = service.create(1, 50);
        var admin = service.join(1, 50, member.roomCode());
        var memberConnection = service.redeem(ticket(member));
        var adminConnection = service.redeem(ticket(admin));
        JWT a = JWT.of(memberConnection.token()), b = JWT.of(adminConnection.token());
        assertEquals("member-1-50", a.getPayload("sub"));
        assertEquals("admin-1-50", b.getPayload("sub"));
        assertEquals(a.getPayload("video").toString(), b.getPayload("video").toString());
        assertTrue(a.getPayload("video").toString().contains("microphone"));
        assertFalse(a.getPayload("video").toString().contains("camera"));
        assertEquals(memberConnection.roomCode(), adminConnection.roomCode());
        assertTrue(memberConnection.expiresAt() - System.currentTimeMillis() / 1000 <= 600);
        verify(values, times(2)).set(startsWith("im:rtc:h5-test:ticket:"), anyString(), eq(Duration.ofMinutes(2)));
    }

    @Test void ticketCannotBeReplayed() {
        var launch = service.create(1, 50);
        service.redeem(ticket(launch));
        assertEquals(410, assertThrows(ServiceException.class, () -> service.redeem(ticket(launch))).getCode());
    }

    @Test void otherTenantAndSecondAdministratorCannotJoin() {
        var launch = service.create(1, 50);
        assertEquals(403, assertThrows(ServiceException.class, () -> service.join(2, 99, launch.roomCode())).getCode());
        service.join(1, 99, launch.roomCode());
        assertEquals(409, assertThrows(ServiceException.class, () -> service.join(1, 100, launch.roomCode())).getCode());
    }

    @Test void roomExpiryInvalidatesEvenUnusedTicket() {
        var launch = service.create(1, 50);
        data.remove("im:rtc:h5-test:room:" + launch.roomCode());
        assertEquals(410, assertThrows(ServiceException.class, () -> service.redeem(ticket(launch))).getCode());
    }

    @Test void disabledDoesNotIssueCredentialsOrWriteRedis() {
        properties.getRtc().setH5TestEnabled(false);
        assertEquals(503, assertThrows(ServiceException.class, () -> service.create(1, 50)).getCode());
        assertTrue(data.isEmpty());
    }

    @Test void invalidCodeIsRejectedAndRepeatedCreateIsLimited() {
        assertEquals(400, assertThrows(ServiceException.class, () -> service.join(1, 1, "123")).getCode());
        service.create(1, 50);
        assertEquals(429, assertThrows(ServiceException.class, () -> service.create(1, 50)).getCode());
    }
}
