package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.integration.*;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** IoT-only assembly, no Guard module/test dependency or real external command. */
class IotExchangeLogTest {
    DriverManagerDataSource source; JdbcTemplate db; JdbcIntegrationExchangeLog journal;
    HttpServer server; ZhongwuyunMonitoringClient client; AtomicReference<String> reply; AtomicInteger sends;
    @BeforeEach void setup()throws Exception {
        source=new DriverManagerDataSource("jdbc:h2:mem:iotlog"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");db=new JdbcTemplate(source);
        String sql=Files.readString(Path.of("../sql/mysql/iot_integration_exchange_log.sql"))
                .replaceAll("(?m)^--.*$","").replace("CHARACTER SET ascii COLLATE ascii_bin","")
                .replaceAll("(?m)^\\s*KEY .*[,]?\\s*$","").replaceAll(",\\s*\\)",")").replaceAll("ENGINE=InnoDB[^;]*","");
        db.execute(sql);journal=new JdbcIntegrationExchangeLog(source,"iot_integration_exchange_log");
        reply=new AtomicReference<>();sends=new AtomicInteger();server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{sends.incrementAndGet();byte[] bytes=reply.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}});server.start();
        var env=new MockEnvironment().withProperty("guard.monitoring.signing-hypothesis","HMAC_SHA256_FIXED_PREFIX")
                .withProperty("guard.zhongwuyun.http.app-key","test-key").withProperty("guard.zhongwuyun.http.app-secret","test-secret")
                .withProperty("guard.zhongwuyun.http.base-url","http://127.0.0.1:"+server.getAddress().getPort())
                .withProperty("guard.zhongwuyun.http.allow-insecure-http","true");
        client=new ZhongwuyunMonitoringClient();ReflectionTestUtils.setField(client,"environment",env);ReflectionTestUtils.setField(client,"exchangeLog",journal);
        TenantContextHolder.setTenantId(1L);
    }
    @AfterEach void cleanup(){server.stop(0);TenantContextHolder.clear();}
    @Test void startStopAndBusinessFailureResponsesAreDurableInIotOwnedTable()throws Exception {
        reply.set("{\"code\":200,\"flag\":true,\"data\":{\"reportId\":\"R1\",\"status\":1}}");client.execute("start","DEV1","R1");
        reply.set("{\"code\":200,\"flag\":true,\"data\":{\"serialNo\":\"DEV1\",\"status\":1}}");client.execute("stop","DEV1","R1");
        reply.set("{\"code\":403,\"flag\":false,\"message\":\"API未授权\"}");
        assertThatThrownBy(()->client.execute("start","DEV1","R1")).hasMessageContaining("未确认");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM iot_integration_exchange_log",Integer.class)).isEqualTo(3);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM iot_integration_exchange_log WHERE state='SUCCESS' AND tenant_id=1 AND serial_no='DEV1' AND report_id='R1'",Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT response_json FROM iot_integration_exchange_log WHERE state='ERROR'",String.class)).contains("403","API未授权");
        assertThat(db.queryForList("SELECT request_json,response_json FROM iot_integration_exchange_log").toString()).doesNotContain("test-key","test-secret");
    }
    @Test void missingJournalPreventsActualVendorCommand() {
        db.execute("DROP TABLE iot_integration_exchange_log");
        assertThatThrownBy(()->client.execute("start","DEV1","R1")).hasMessageContaining("记录保存失败");
        assertThat(sends.get()).isZero();
    }
    @Test void buttonRequestAndActualAppResponseAreRecordedSeparately()throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(new TestButtons()).addFilters(new IntegrationExchangeFilter(journal,Map.of(
                "/admin-api/iot/third-party-monitoring/start","MONITOR_START_CLICK",
                "/admin-api/iot/third-party-monitoring/stop","MONITOR_STOP_CLICK"))).build();
        mvc.perform(post("/admin-api/iot/third-party-monitoring/start").param("deviceId","90").header("Authorization","Bearer private"))
                .andExpect(status().isOk());
        mvc.perform(post("/admin-api/iot/third-party-monitoring/stop").param("deviceId","90"))
                .andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM iot_integration_exchange_log WHERE direction='INBOUND'",Integer.class)).isEqualTo(2);
        assertThat(db.queryForList("SELECT request_json,response_json FROM iot_integration_exchange_log").toString()).contains("90","R1").doesNotContain("private","Authorization");
    }
    @RestController static class TestButtons {
        @PostMapping({"/admin-api/iot/third-party-monitoring/start","/admin-api/iot/third-party-monitoring/stop"})
        public Map<String,Object> action(@RequestParam Long deviceId){return Map.of("code",0,"data",Map.of("reportId","R1","deviceId",deviceId));}
    }
}
