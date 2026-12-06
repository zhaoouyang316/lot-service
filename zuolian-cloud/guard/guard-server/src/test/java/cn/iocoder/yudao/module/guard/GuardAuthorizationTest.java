package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.module.guard.api.integration.GuardIntegrationApiImpl;
import cn.iocoder.yudao.module.guard.controller.admin.integration.GuardIntegrationController;
import cn.iocoder.yudao.module.guard.framework.security.GuardAccessPolicy;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunHttpConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.ZhongwuyunMqttConnectivityProbe;
import cn.iocoder.yudao.module.guard.service.integration.GuardIntegrationService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import java.time.Clock;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class GuardAuthorizationTest {
    @Test void localApiAndAdminDenyAdminWithoutPermission() { verifyDenied(2, false); }
    @Test void rpcDeniesMemberEvenWhenNumericIdAndPermissionMatchAdmin() { verifyDenied(1, true); }

    private void verifyDenied(int userType, boolean permission) {
        var user = new LoginUser().setId(1L).setUserType(userType);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            context.getBean(TestPermissions.class).allowed = permission;
            var service = context.getBean(GuardIntegrationService.class);
            assertThatThrownBy(new GuardIntegrationController(service)::checkConnectivity)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> new GuardIntegrationApiImpl(service).checkConnectivity(null))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(context.getBean(ZhongwuyunHttpConnectivityProbe.class),
                    context.getBean(ZhongwuyunMqttConnectivityProbe.class));
        } finally { SecurityContextHolder.clearContext(); }
    }
    public static class TestPermissions {
        public boolean allowed;
        public boolean hasPermission(String permission) { return allowed; }
    }
    @TestConfiguration(proxyBeanMethods = false) @EnableMethodSecurity
    static class TestConfig {
        @Bean("ss") TestPermissions permissions() { return new TestPermissions(); }
        @Bean("guardAccessPolicy") GuardAccessPolicy policy() { return new GuardAccessPolicy(); }
        @Bean ZhongwuyunProperties properties() {
            var p = new ZhongwuyunProperties(); p.setConnectivityEnabled(true); return p;
        }
        @Bean ZhongwuyunHttpConnectivityProbe http() { return mock(ZhongwuyunHttpConnectivityProbe.class); }
        @Bean ZhongwuyunMqttConnectivityProbe mqtt() { return mock(ZhongwuyunMqttConnectivityProbe.class); }
        @Bean GuardIntegrationService service(ZhongwuyunProperties p,
                ZhongwuyunHttpConnectivityProbe h, ZhongwuyunMqttConnectivityProbe m) {
            return new GuardIntegrationService(p, h, m, Clock.systemUTC());
        }
    }
}
