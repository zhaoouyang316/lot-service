package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.guard.GuardServerApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;

/** 实际 Feign/HTTP 往返，认证下游使用本机协议桩，不访问真实院端或设备。 */
@SpringBootTest(classes = GuardServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=guard", "guard.local-config=__guard_test_missing__.properties",
                "guard.zhongwuyun.connectivity-enabled=false", "guard.diagnostics.http-enabled=true",
                "server.address=127.0.0.1"})
class GuardStandaloneRpcTest {
    private static final AtomicInteger TOKEN_CALLS = new AtomicInteger();
    private static final AtomicInteger PERMISSION_CALLS = new AtomicInteger();
    private static final HttpServer SYSTEM = createSystemStub();
    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper mapper;

    private static HttpServer createSystemStub() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/rpc-api/system/oauth2/token/check", exchange -> {
                TOKEN_CALLS.incrementAndGet();
                byte[] body = ("{\"code\":0,\"data\":{\"userId\":99,\"userType\":2,"
                        + "\"tenantId\":1,\"scopes\":[],\"userInfo\":{},\"expiresTime\":4102444800000}}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.createContext("/rpc-api/system/permission/has-any-permissions", exchange -> {
                PERMISSION_CALLS.incrementAndGet();
                byte[] body = "{\"code\":0,\"data\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.start();
            return server;
        } catch (IOException ex) { throw new IllegalStateException("Could not bind local test stub", ex); }
    }
    @DynamicPropertySource
    static void rpcAddresses(DynamicPropertyRegistry registry) {
        // 使用与真实 local.yaml 相同的变量，验证 contextId 对应的 URL 配置确实生效。
        registry.add("GUARD_SYSTEM_URL", () -> "http://127.0.0.1:" + SYSTEM.getAddress().getPort());
        registry.add("GUARD_INFRA_URL", () -> "http://127.0.0.1:" + SYSTEM.getAddress().getPort());
    }
    @AfterAll static void stopStub() { SYSTEM.stop(0); }

    @Test void realFeignClientsValidateTokenAndPermissionBeforeReturningDiagnostics() throws Exception {
        var headers = new HttpHeaders(); headers.setBearerAuth("local-rpc-test-token");
        for (String path : new String[]{"/admin-api/guard/integration/connectivity/check",
                "/rpc-api/guard/integration/connectivity/check"}) {
            var response = rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class);
            var json = mapper.readTree(response.getBody());
            assertThat(json.path("code").asInt()).isZero();
            assertThat(json.path("data").path("http").path("state").asText()).isEqualTo("DISABLED");
        }
        assertThat(TOKEN_CALLS.get()).isGreaterThanOrEqualTo(2);
        assertThat(PERMISSION_CALLS.get()).isGreaterThanOrEqualTo(1);
    }
}
