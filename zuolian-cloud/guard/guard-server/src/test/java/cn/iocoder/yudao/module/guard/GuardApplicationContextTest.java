package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.guard.GuardServerApplication;
import cn.iocoder.yudao.module.guard.api.integration.GuardIntegrationApi;
import cn.iocoder.yudao.module.guard.api.integration.GuardIntegrationApiImpl;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import cn.iocoder.yudao.guard.GuardStandaloneRpcConfiguration;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.dto.OAuth2AccessTokenCheckRespDTO;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;

import java.time.LocalDateTime;

import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.util.AopTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = GuardServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"spring.config.name=guard", "guard.local-config=__guard_test_missing__.properties", "guard.zhongwuyun.connectivity-enabled=false", "guard.diagnostics.http-enabled=true", "server.address=127.0.0.1"})
class GuardApplicationContextTest {
    @MockBean
    GuardStandaloneRpcConfiguration.TokenClient tokens;
    @MockBean
    GuardStandaloneRpcConfiguration.PermissionClient permissions;
    @Autowired
    TestRestTemplate rest;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    GuardIntegrationApi api;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void routesKeepAdminAndRpcPrefixesAndRequireLogin() throws Exception {
        assertThat(AopTestUtils.<Object>getUltimateTargetObject(api)).isInstanceOf(GuardIntegrationApiImpl.class);
        var paths = mappings.getHandlerMethods().keySet().stream().flatMap(info -> info.getPatternValues().stream()).toList();
        assertThat(paths).contains("/admin-api/guard/integration/connectivity/check", "/rpc-api/guard/integration/connectivity/check");
        assertThat(paths).doesNotContain("/v2-pass/guard/report/notice", "/v2-pass/guard/report/result");
        for (String path : paths.stream().filter(p -> p.contains("/connectivity/check")).toList()) {
            var response = rest.postForEntity(path, null, String.class);
            assertThat(mapper.readTree(response.getBody()).path("code").asInt()).isEqualTo(401);
        }
    }

    @Test
    void authorizedAdminCanCallRealHttpEndpointWithDiagnosticsDisabled() throws Exception {
        var token = new OAuth2AccessTokenCheckRespDTO().setUserId(9L).setUserType(2).setTenantId(1L).setExpiresTime(LocalDateTime.now().plusHours(1));
        when(tokens.checkAccessToken("unit-admin-token")).thenReturn(CommonResult.success(token));
        when(permissions.hasAnyPermissions(eq(9L), any(String[].class))).thenReturn(CommonResult.success(true));
        var headers = new HttpHeaders();
        headers.setBearerAuth("unit-admin-token");
        for (String path : new String[]{"/admin-api/guard/integration/connectivity/check", "/rpc-api/guard/integration/connectivity/check"}) {
            var response = rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class);
            var json = mapper.readTree(response.getBody());
            assertThat(json.path("code").asInt()).isZero();
            assertThat(json.path("data").path("http").path("state").asText()).isEqualTo("DISABLED");
            assertThat(json.path("data").path("httpAuthentication").asText()).isEqualTo("UNVERIFIED");
        }
    }

    @Test
    void forgedLoginUserHeaderCannotReplaceARealToken() throws Exception {
        var headers = new HttpHeaders();
        headers.set("login-user", "{\"id\":1,\"userType\":2,\"tenantId\":1,\"visitTenantId\":2}");
        for (String path : new String[]{"/admin-api/guard/integration/connectivity/check", "/rpc-api/guard/integration/connectivity/check"}) {
            var response = rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class);
            assertThat(mapper.readTree(response.getBody()).path("code").asInt()).isEqualTo(401);
        }
    }

    @Test
    void anonymousPingWorksWithoutAuthenticationOrExternalDependencies() throws Exception {
        String path = "/v2-pass/guard/test/ping";
        var response = rest.getForEntity(path, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var json = mapper.readTree(response.getBody());
        assertThat(json.path("code").asInt()).isZero();
        assertThat(json.path("data").path("service").asText()).isEqualTo("guard-server");
        assertThat(json.path("data").path("status").asText()).isEqualTo("UP");
        org.mockito.Mockito.verifyNoInteractions(tokens, permissions);
        // 仅放行指定 GET，不把同一路径的其他方法或整个 Guard 模块开放。
        var post = rest.postForEntity(path, null, String.class);
        assertThat(mapper.readTree(post.getBody()).path("code").asInt()).isEqualTo(401);
    }
}
