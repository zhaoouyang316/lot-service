package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.guard.GuardServerApplication;
import cn.iocoder.yudao.guard.GuardStandaloneRpcConfiguration;
import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.mock.mockito.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest(classes=GuardServerApplication.class, webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"spring.config.name=guard", "guard.local-config=__missing_callback_test__.properties",
                "guard.zhongwuyun.callback.enabled=true",
                "server.address=127.0.0.1",
                "spring.autoconfigure.exclude=org.redisson.spring.starter.RedissonAutoConfigurationV2,cn.iocoder.yudao.framework.redis.config.YudaoRedisAutoConfiguration,cn.iocoder.yudao.framework.redis.config.YudaoCacheAutoConfiguration"})
@Import(GuardReportCallbackTest.Database.class)
class GuardReportCallbackTest {
    private static final String NOTICE="/v2-pass/guard/report/notice";
    private static final String RESULT="/v2-pass/guard/report/result";
    private static final String BODY="{\"serialNo\":\"TEST-SN\",\"reportId\":\"TEST-RPT\",\"type\":1}";
    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper mapper;
    @Autowired DataSource source;
    @SpyBean GuardCallbackInbox inbox;
    @MockBean GuardStandaloneRpcConfiguration.TokenClient tokens;
    @MockBean GuardStandaloneRpcConfiguration.PermissionClient permissions;

    @TestConfiguration(proxyBeanMethods=false)
    static class Database {
        @Bean DataSource dataSource() throws Exception {
            var dataSource=new DriverManagerDataSource("jdbc:h2:mem:guard_callbacks;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
            try(var connection=dataSource.getConnection(); var statement=connection.createStatement()) {
                statement.execute("CREATE TABLE guard_callback_inbox (id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                        +"event_key CHAR(64) NOT NULL UNIQUE,event_kind VARCHAR(16) NOT NULL,serial_no VARCHAR(128) NOT NULL,"
                        +"report_id VARCHAR(31) NOT NULL,payload_json TEXT NOT NULL,processing_state VARCHAR(32) NOT NULL,received_at TIMESTAMP NOT NULL,"
                        +"last_received_at TIMESTAMP NOT NULL,delivery_count BIGINT NOT NULL DEFAULT 1)");
                String logSql=java.nio.file.Files.readString(java.nio.file.Path.of("../sql/mysql/guard_integration_exchange_log.sql"))
                        .replaceAll("(?m)^--.*$","").replace("CHARACTER SET ascii COLLATE ascii_bin","")
                        .replace("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","");
                statement.execute(logSql);
            }
            return dataSource;
        }
    }
    @BeforeEach void clearInbox() throws Exception {
        try(var connection=source.getConnection();var statement=connection.createStatement()) {statement.executeUpdate("DELETE FROM guard_callback_inbox");}
    }
    @AfterEach void noUserLoginRpc() { verifyNoInteractions(tokens, permissions); }
    private ResponseEntity<String> post(String path,String body) {
        var headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.postForEntity(path,new HttpEntity<>(body,headers),String.class);
    }
    private int rows() throws Exception {
        try(var c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM guard_callback_inbox")){r.next();return r.getInt(1);}
    }
    @Test void noticeAcknowledgesOnlyAfterCommitAndDuplicateSurvivesNewRepositoryInstance() throws Exception {
        var response=post(NOTICE,BODY);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var ack=mapper.readTree(response.getBody());
        assertThat(ack.path("code").asText()).isEqualTo("200");
        assertThat(ack.path("flag").asBoolean()).isTrue();
        assertThat(ack.has("data")).isFalse();
        assertThat(post(NOTICE,BODY).getStatusCode().value()).isEqualTo(200);
        try(var c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT event_key,processing_state,payload_json FROM guard_callback_inbox")) {
            assertThat(r.next()).isTrue();
            assertThat(r.getString(2)).isEqualTo("PENDING_QUERY");
            assertThat(mapper.readTree(r.getString(3)).path("type").asInt()).isEqualTo(1);
            assertThat(new GuardCallbackInbox(source).save(r.getString(1),"NOTICE","TEST-SN","TEST-RPT",BODY)).isFalse();
        }
        assertThat(rows()).isEqualTo(1);
        // 补传资料后供应商可能为同一reportId再次notice；旧事件已处理时可重新排队查询。
        try(var c=source.getConnection();var s=c.createStatement()) {s.executeUpdate("UPDATE guard_callback_inbox SET processing_state='DONE'");}
        assertThat(post(NOTICE,BODY).getStatusCode().value()).isEqualTo(200);
        try(var c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT processing_state FROM guard_callback_inbox")) {
            r.next();assertThat(r.getString(1)).isEqualTo("PENDING_QUERY");
        }
    }
    @Test void resultNormalizesTestUrlAndDeduplicatesRetriesWithChangedTimestamp() throws Exception {
        String body="{\"serialNo\":\"TEST-SN\",\"reportId\":\"TEST-RPT\",\"reportType\":\"SLEEP\","
                +"\"reportUrl\":\"https://healthtest.woosleep.cn/web/report?reportId=TEST-RPT&x=a%2Bb\","
                +"\"timestamp\":1000,\"status\":\"COMPLETED\"}";
        assertThat(post(RESULT,body).getStatusCode().value()).isEqualTo(200);
        assertThat(post(RESULT,body.replace("1000","2000")).getStatusCode().value()).isEqualTo(200);
        assertThat(rows()).isEqualTo(1);
        try(var c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT payload_json FROM guard_callback_inbox")) {
            r.next(); assertThat(mapper.readTree(r.getString(1)).path("reportUrl").asText())
                    .isEqualTo("http://healthtest.woosleep.cn/web/report?reportId=TEST-RPT&x=a%2Bb");
        }
        assertThat(post(RESULT,body.replace("COMPLETED","FAILED")).getStatusCode().value()).isEqualTo(200);
        assertThat(rows()).isEqualTo(2);
    }
    @Test void supplierDocumentNeedsOnlyJsonAndExternalUserIdentityIsIgnored() throws Exception {
        assertThat(post(NOTICE,BODY).getStatusCode().value()).isEqualTo(200);
        var headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("tenant-id","invalid-tenant");headers.set("Authorization","Bearer unrelated-supplier-token");
        headers.set("login-user","{\"id\":1,\"tenantId\":2}");
        var response=rest.postForEntity(NOTICE,new HttpEntity<>(BODY,headers),String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(mapper.readTree(response.getBody()).path("flag").asBoolean()).isTrue();
        assertThat(rows()).isEqualTo(1);
    }
    @Test void invalidPayloadAndUnsafeUrlNeverEnterInbox() throws Exception {
        for(String body:List.of("{", "{}", BODY.replace("\"type\":1","\"type\":2"))) {
            var response=post(NOTICE,body);
            assertThat(response.getStatusCode().value()).isEqualTo(400);
            assertThat(mapper.readTree(response.getBody()).path("flag").asBoolean()).isFalse();
        }
        String unsafe="{\"serialNo\":\"TEST-SN\",\"reportId\":\"TEST-RPT\",\"reportType\":\"SLEEP\","
                +"\"reportUrl\":\"file:///etc/passwd\",\"timestamp\":1000,\"status\":\"COMPLETED\"}";
        assertThat(post(RESULT,unsafe).getStatusCode().value()).isEqualTo(400);
        assertThat(post(NOTICE," ".repeat(33000)).getStatusCode().value()).isEqualTo(413);
        assertThat(rows()).isZero();
    }
    @Test void storageFailureReturnsRetryableFailureInsteadOfFalseSuccess() throws Exception {
        doThrow(new IllegalStateException("private storage failure" )).doCallRealMethod().when(inbox)
                .save(anyString(),anyString(),anyString(),anyString(),anyString());
        var response=post(NOTICE,BODY);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).doesNotContain("private storage failure");
        assertThat(rows()).isZero();
        assertThat(post(NOTICE,BODY).getStatusCode().value()).isEqualTo(200);
        assertThat(rows()).isEqualTo(1);
    }
    @Test void concurrentDuplicateCallbacksCreateExactlyOneRow() throws Exception {
        var executor=Executors.newFixedThreadPool(6);
        try {
            var jobs=new ArrayList<Callable<Integer>>();
            for(int i=0;i<6;i++) {jobs.add(()->post(NOTICE,BODY).getStatusCode().value());}
            for(var result:executor.invokeAll(jobs)) {assertThat(result.get()).isEqualTo(200);}
        } finally {executor.shutdownNow();}
        assertThat(rows()).isEqualTo(1);
        try(var c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT delivery_count FROM guard_callback_inbox")) {
            r.next();assertThat(r.getInt(1)).isEqualTo(6);
        }
    }
}

