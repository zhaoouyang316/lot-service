package cn.iocoder.yudao.module.guard.framework.security;

import cn.iocoder.yudao.framework.security.config.AuthorizeRequestsCustomizer;
import cn.iocoder.yudao.module.guard.enums.GuardApiConstants;
import cn.iocoder.yudao.framework.web.config.WebProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

@Configuration(value = "guardSecurityConfiguration", proxyBeanMethods = false)
public class GuardSecurityConfiguration {
    @Bean("guardIdentityHeaderFilter")
    public FilterRegistrationBean<GuardIdentityHeaderFilter> guardIdentityHeaderFilter(WebProperties web) {
        var registration = new FilterRegistrationBean<>(new GuardIdentityHeaderFilter(web));
        registration.setOrder(-106); // 在 TenantContext(-104) 与 Spring Security(-100) 之前。
        return registration;
    }

    @Bean("guardAuthorizeRequestsCustomizer")
    public AuthorizeRequestsCustomizer guardAuthorizeRequestsCustomizer() {
        return new AuthorizeRequestsCustomizer() {
            @Override
            public void customize(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry registry) {
                registry.requestMatchers("/guard-ws/**").permitAll(); // Upgrade only; first frame requires one-use authorized ticket.
                // 11 design (2026-11-10): control-hub screen has no member login — the path is open,
                // identity comes from X-Hub-Id resolution per request (IoT hub-identity, 401/403 there).
                // GuardIdentityHeaderFilter still strips login-user headers on /app-api/guard/**.
                registry.requestMatchers(buildAppApi("/guard/hub/**")).permitAll();
                registry.requestMatchers(buildAdminApi("/guard/**"), GuardApiConstants.PREFIX + "/**")
                        .authenticated();
            }
        };
    }
}
