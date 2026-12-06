package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.framework.common.util.integration.*;
import cn.iocoder.yudao.module.guard.controller.callback.*;
import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.GuardSimpleReportClient;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackFilter;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

/** Real H2 JDBC persistence + loopback HTTP + MVC filters, no real credentials/devices. */
class IntegrationExchangePersistenceTest {
    DriverManagerDataSource source; JdbcTemplate db; JdbcIntegrationExchangeLog journal;
    @BeforeEach void setup()throws Exception {
        source=new DriverManagerDataSource("jdbc:h2:mem:audit"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        db=new JdbcTemplate(source);
        Path root=Path.of("../..").toAbsolutePath().normalize();
        schema(root.resolve("guard/sql/mysql/guard_integration_exchange_log.sql"));
        schema(root.resolve("guard/sql/mysql/guard_callback_inbox.sql"));
        journal=new JdbcIntegrationExchangeLog(source,"guard_integration_exchange_log");
    }
    void schema(Path file)throws Exception {
        String sql=Files.readString(file).replaceAll("(?m)^--.*$","")
                .replaceAll("CHARACTER SET ascii COLLATE ascii_bin","")
                .replaceAll("(?m)^\\s*KEY .*[,]?\\s*$","")
                .replaceAll(",\\s*\\)",")").replaceAll("ENGINE=InnoDB[^;]*","");
        db.execute(sql);
    }
    @Test void eachCallbackDeliveryHasBodyAndActualAckAndInvalidRequestsAreRetained()throws Exception {
        var controller=new GuardReportCallbackController(new GuardCallbackInbox(source),new ObjectMapper());
        var filter=new GuardCallbackConfiguration().exchangeFilter(journal).getFilter();
        var mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GuardCallbackExceptionHandler())
                .addFilters(filter,new GuardCallbackFilter()).build();
        String notice="{\"serialNo\":\"TEST-DEV\",\"reportId\":\"TEST-R1\",\"type\":1}";
        for(int i=0;i<2;i++)mvc.perform(post("/v2-pass/guard/report/notice").contentType("application/json").content(notice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flag").value(true));
        mvc.perform(post("/v2-pass/guard/report/notice").contentType("application/json").content("{\"serialNo\":\"TEST-DEV\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v2-pass/guard/report/result").contentType("application/json").content("{\"serialNo\":\"TEST-DEV\",\"reportId\":\"TEST-R1\",\"reportType\":\"SLEEP\",\"reportUrl\":\"https://healthtest.woosleep.cn/web/quickCheckReport?reportId=TEST-R1\",\"timestamp\":1793610000000,\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_integration_exchange_log",Integer.class)).isEqualTo(4);
        assertThat(db.queryForObject("SELECT tenant_id FROM guard_integration_exchange_log WHERE operation='REPORT_RESULT'",Long.class)).isEqualTo(1L);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox WHERE event_kind='NOTICE'",Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT delivery_count FROM guard_callback_inbox WHERE event_kind='NOTICE'",Long.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT response_json FROM guard_integration_exchange_log WHERE http_status=400",String.class)).contains("回调参数错误");
        assertThat(db.queryForList("SELECT request_json,response_json FROM guard_integration_exchange_log WHERE state='SUCCESS'")).allSatisfy(row->{
            assertThat(row.get("REQUEST_JSON").toString()).contains("TEST-R1");
            assertThat(row.get("RESPONSE_JSON").toString()).contains("回调接收成功");
        });
    }
    @Test void credentialsAreRedactedButHealthJsonIsNotTruncatedAndBusiness205IsRejected() {
        String detail="x".repeat(70000);
        var entry=journal.begin("OUTBOUND","SIMPLE_REPORT_QUERY","POST","/simple",1L,"TEST-DEV","TEST-R1","{\"appSecret\":\"private\",\"nested\":{\"password\":\"pw\"},\"reportId\":\"TEST-R1\"}");
        journal.complete(entry,200,"{\"code\":205,\"flag\":false,\"data\":{\"detail\":\""+detail+"\",\"reportUrl\":\"https://example.invalid/report?token=secret&reportId=TEST-R1\"}}",null);
        var row=db.queryForMap("SELECT * FROM guard_integration_exchange_log WHERE id=?",entry.id());
        assertThat(row.get("REQUEST_JSON").toString()).doesNotContain("private","pw").contains("[REDACTED]");
        assertThat(row.get("RESPONSE_JSON").toString()).contains(detail,"reportId=TEST-R1").doesNotContain("token=secret");
        assertThat(row.get("STATE")).isEqualTo("REJECTED");assertThat(row.get("BUSINESS_CODE")).isEqualTo("205");
    }
    @Test void intentIsCommittedIndependentlyAndErrorIsRetainedWithoutExceptionMessage()throws Exception {
        db.execute("CREATE TABLE business_test (id INT PRIMARY KEY)");
        try(var connection=source.getConnection()) {
            connection.setAutoCommit(false);connection.createStatement().execute("INSERT INTO business_test VALUES(1)");
            var entry=journal.begin("OUTBOUND","MONITOR_START","POST","/start",1L,"TEST-DEV","TEST-R1","{}");
            journal.complete(entry,null,null,"HttpTimeoutException");connection.rollback();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM business_test",Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT state FROM guard_integration_exchange_log",String.class)).isEqualTo("ERROR");
        assertThat(db.queryForObject("SELECT error_type FROM guard_integration_exchange_log",String.class)).isEqualTo("HttpTimeoutException");
    }
    @Test void missingLogTableFailsBeforeCallbackIsAcknowledgedOrProcessed()throws Exception {
        db.execute("DROP TABLE guard_integration_exchange_log");
        var controller=new GuardReportCallbackController(new GuardCallbackInbox(source),new ObjectMapper());
        var mvc=MockMvcBuilders.standaloneSetup(controller).addFilters(new IntegrationExchangeFilter(journal,Map.of("/v2-pass/guard/report/notice","REPORT_NOTICE"))).build();
        mvc.perform(post("/v2-pass/guard/report/notice").contentType("application/json").content("{\"serialNo\":\"TEST-DEV\",\"reportId\":\"TEST-R1\",\"type\":1}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox",Integer.class)).isZero();
    }
    @Test void failedCompletionReturns503AndLeavesPendingIntentEvenIfInboxAlreadyCommitted()throws Exception {
        var failing=spy(journal);doThrow(new IllegalStateException("storage")).when(failing).complete(any(),any(),any(),any());
        var controller=new GuardReportCallbackController(new GuardCallbackInbox(source),new ObjectMapper());
        var mvc=MockMvcBuilders.standaloneSetup(controller).addFilters(new IntegrationExchangeFilter(failing,Map.of("/v2-pass/guard/report/notice","REPORT_NOTICE"))).build();
        mvc.perform(post("/v2-pass/guard/report/notice").contentType("application/json").content("{\"serialNo\":\"TEST-DEV\",\"reportId\":\"TEST-R1\",\"type\":1}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox",Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT state FROM guard_integration_exchange_log",String.class)).isEqualTo("PENDING");
    }
    @Test void simpleClientPersistsSuccessNotReadyAndHttpFailureWithRawJson()throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var reply=new AtomicReference<>("{\"code\":200,\"flag\":true,\"data\":{\"report_id\":\"TEST-R1\",\"average_heart_rate\":{\"value\":72}}}");
        var status=new java.util.concurrent.atomic.AtomicInteger(200);
        server.createContext("/openapi/v3/monitor/simple-result",exchange->{
            byte[] body=reply.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.sendResponseHeaders(status.get(),body.length);
            try(var out=exchange.getResponseBody()){out.write(body);}
        });server.start();
        try {
            var env=new MockEnvironment().withProperty("guard.monitoring.signing-hypothesis","HMAC_SHA256_FIXED_PREFIX")
                    .withProperty("guard.zhongwuyun.http.app-key","test-key").withProperty("guard.zhongwuyun.http.app-secret","test-secret")
                    .withProperty("guard.zhongwuyun.http.base-url","http://127.0.0.1:"+server.getAddress().getPort())
                    .withProperty("guard.zhongwuyun.http.allow-insecure-http","true");
            var client=new GuardSimpleReportClient();ReflectionTestUtils.setField(client,"environment",env);ReflectionTestUtils.setField(client,"exchangeLog",journal);
            assertThat(client.query(1L,"TEST-DEV","TEST-R1").path("data").path("average_heart_rate").path("value").asInt()).isEqualTo(72);
            reply.set("{\"code\":205,\"flag\":false,\"data\":\"\",\"message\":\"无有效报告\"}");
            assertThat(client.query(1L,"TEST-DEV","TEST-R1").path("code").asInt()).isEqualTo(205);
            status.set(503);reply.set("{\"code\":503,\"flag\":false}");
            assertThatThrownBy(()->client.query(1L,"TEST-DEV","TEST-R1")).hasMessageContaining("HTTP状态 503");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM guard_integration_exchange_log",Integer.class)).isEqualTo(3);
            assertThat(db.queryForObject("SELECT response_json FROM guard_integration_exchange_log WHERE state='SUCCESS'",String.class)).contains("average_heart_rate");
            assertThat(db.queryForObject("SELECT business_code FROM guard_integration_exchange_log WHERE state='REJECTED'",String.class)).isEqualTo("205");
            assertThat(db.queryForObject("SELECT http_status FROM guard_integration_exchange_log WHERE state='ERROR'",Integer.class)).isEqualTo(503);
            assertThat(db.queryForList("SELECT request_json,response_json FROM guard_integration_exchange_log").toString()).doesNotContain("test-key","test-secret","X-Signature");
        } finally {server.stop(0);}
    }
    @Test void nonJsonIsFingerprintedAndUnknownTableNameIsRejected() {
        assertThat(JdbcIntegrationExchangeLog.sanitize("{\"ak\":\"a-key\",\"sk\":\"s-key\"}")).doesNotContain("a-key","s-key");
        assertThat(JdbcIntegrationExchangeLog.sanitize("Authorization: Bearer private")).contains("nonJsonOmitted").doesNotContain("private");
        assertThatThrownBy(()->new JdbcIntegrationExchangeLog(source,"guard_callback_inbox")).isInstanceOf(IllegalArgumentException.class);
    }
}
