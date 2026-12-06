package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.guard.controller.callback.GuardReportCallbackController;
import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import cn.iocoder.yudao.module.guard.monitoring.TrialZhongwuyunSigner;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import java.math.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/**
 * DESIGN PROTOTYPE ONLY: no production app-api implementation is introduced by this test.
 * Real local HTTP + real H2 storage + existing callback controller/inbox validate the proposed
 * lifecycle and persistence contract. Vendor responses/signatures are explicit fixtures;
 * this is NOT proof of vendor upload compatibility, MySQL 5.7 or TDengine acceptance.
 */
class GuardMeasurementDesignFlowTest {
    Fixture f;
    @BeforeEach void setup() throws Exception { f=new Fixture(); }
    @AfterEach void close() { f.close(); }
    record Profile(int age,int gender,BigDecimal height,BigDecimal weight) {
        Profile {
            if(age<1 || age>120 || (gender!=1 && gender!=2) || height.signum()<=0 || weight.signum()<=0)
                throw new IllegalArgumentException("invalid profile");
        }
        String bmi() { var metres=height.movePointLeft(2);return weight.divide(metres.multiply(metres),2,RoundingMode.HALF_UP).toPlainString(); }
    }
    Profile profile() { return new Profile(32,2,new BigDecimal("178"),new BigDecimal("70")); }

    @Test void uploadStoresOriginalArrayThenBothReportVariantsAndSupplementSnapshot() throws Exception {
        long id=f.create(1,7,"UPLOAD","req-1",List.of(65,64,68,66),0,profile());
        assertThat(f.db.queryForObject("SELECT heart_data FROM guard_measurement_upload WHERE measurement_id=?",String.class,id)).isEqualTo("[65,64,68,66]");
        var upload=f.requests.get("/openapi/v2/monitor/upload").get(0);
        assertThat(upload.path("heart_data").size()).isEqualTo(4);assertThat(upload.path("frq").asInt()).isZero();
        assertThat(upload.has("age")).isFalse(); // Intentional SIMPLE_THEN_DETAIL strategy.
        f.notice(id,"TEST-SN");assertThat(f.fetch(id,"SIMPLE",0)).isTrue();f.supplement(id);
        var supplement=f.requests.get("/openapi/v3/monitor/supplement-user-info").get(0);
        assertThat(supplement.path("gender").asText()).isEqualTo("2");
        assertThat(supplement.path("weight").asText()).isEqualTo("70");assertThat(supplement.path("bmi").asText()).isEqualTo("22.09");
        f.notice(id,"TEST-SN");assertThat(f.fetch(id,"DETAIL",1)).isTrue();
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_measurement_report WHERE measurement_id=? AND state='READY'",Integer.class,id)).isEqualTo(2);
        int before=f.totalCalls();assertThat(f.readReport(1,7,id,"SIMPLE").path("average_heart_rate").path("value").asInt()).isEqualTo(71);
        assertThat(f.readReport(1,7,id,"DETAIL").has("extra_metric")).isTrue();assertThat(f.totalCalls()).isEqualTo(before);
    }
    @Test void deviceStartStopUseSameReportAndDoNotConfuseUploadWithHardwareCommands() throws Exception {
        long id=f.create(1,7,"DEVICE","start-1",null,0,profile());String report=f.report(id);
        assertThat(f.requests.get("/openapi/v2/monitoring/start").get(0).path("reportId").asText()).isEqualTo(report);
        f.stop(1,7,id);f.stop(1,7,id);
        assertThat(f.requests.get("/openapi/v2/monitoring/stop")).hasSize(1);
        assertThat(f.requests.get("/openapi/v2/monitoring/stop").get(0).path("reportId").asText()).isEqualTo(report);
        long upload=f.create(1,7,"UPLOAD","upload-2",List.of(71,72),1,null);
        assertThatThrownBy(()->f.stop(1,7,upload)).hasMessageContaining("upload has no hardware task");
    }
    @Test void uploadIdempotencyBindsContentAndDoesNotResend() throws Exception {
        long first=f.create(1,7,"UPLOAD","same",List.of(70,71),0,null);
        assertThat(f.create(1,7,"UPLOAD","same",List.of(70,71),0,null)).isEqualTo(first);
        assertThat(f.requests.get("/openapi/v2/monitor/upload")).hasSize(1);
        assertThatThrownBy(()->f.create(1,7,"UPLOAD","same",List.of(70,72),0,null)).hasMessageContaining("idempotency conflict");
    }
    @Test void notReadyDoesNotBecomeFailedAndDuplicateNoticeCanWakeDetailStage() throws Exception {
        long id=f.create(1,7,"UPLOAD","pending",List.of(70,71),0,profile());
        f.reportReady=false;f.notice(id,"TEST-SN");assertThat(f.fetch(id,"SIMPLE",0)).isFalse();
        assertThat(f.db.queryForObject("SELECT state FROM guard_measurement_report WHERE measurement_id=? AND report_kind='SIMPLE'",String.class,id)).isEqualTo("PENDING");
        f.reportReady=true;assertThat(f.fetch(id,"SIMPLE",0)).isTrue();f.supplement(id);
        f.db.update("UPDATE guard_callback_inbox SET processing_state='DONE'");f.notice(id,"TEST-SN");
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox",Integer.class)).isEqualTo(1);
        assertThat(f.db.queryForObject("SELECT processing_state FROM guard_callback_inbox",String.class)).isEqualTo("PENDING_QUERY");
        assertThat(f.fetch(id,"DETAIL",1)).isTrue();
    }
    @Test void memberAndTenantIsolationPreventReadAndDeviceCommands() throws Exception {
        long id=f.create(1,7,"DEVICE","owned",null,0,null);int calls=f.totalCalls();
        assertThatThrownBy(()->f.stop(1,8,id)).hasMessageContaining("not owned");
        assertThatThrownBy(()->f.readReport(2,7,id,"SIMPLE")).hasMessageContaining("not owned");
        assertThatThrownBy(()->f.create(2,7,"UPLOAD","cross",List.of(70),0,null)).hasMessageContaining("binding missing");
        assertThat(f.totalCalls()).isEqualTo(calls);
    }
    @Test void ambiguousStartKeepsReportAndDeviceSlotWithoutAutomaticRetry() throws Exception {
        f.rejectCommand=true;
        assertThatThrownBy(()->f.create(1,7,"DEVICE","uncertain",null,0,null)).hasMessageContaining("unknown command");
        assertThat(f.db.queryForObject("SELECT state FROM guard_measurement",String.class)).isEqualTo("UNKNOWN");
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_measurement_device_slot",Integer.class)).isEqualTo(1);
        assertThat(f.db.queryForObject("SELECT report_id FROM guard_measurement",String.class)).hasSize(31);
        assertThatThrownBy(()->f.create(1,7,"DEVICE","uncertain",null,0,null)).hasMessageContaining("command pending");
        assertThatThrownBy(()->f.create(1,7,"DEVICE","another",null,0,null)).hasMessageContaining("device busy");
        assertThat(f.requests.get("/openapi/v2/monitoring/start")).hasSize(1);
    }
    @Test void invalidSamplesRejectedBeforeNetworkAndProfileUsesVendorGenderAndKg() {
        assertThatThrownBy(()->f.create(1,7,"UPLOAD","empty",List.of(),0,null)).hasMessageContaining("samples");
        assertThatThrownBy(()->f.create(1,7,"UPLOAD","nan",List.of(Double.NaN),0,null)).hasMessageContaining("samples");
        assertThatThrownBy(()->f.create(1,7,"UPLOAD","frequency",List.of(70),2,null)).hasMessageContaining("frequency");
        assertThatThrownBy(()->new Profile(32,0,new BigDecimal("178"),new BigDecimal("70"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(profile().bmi()).isEqualTo("22.09");assertThat(f.totalCalls()).isZero();
    }
    @Test void callbackCannotBindDifferentSerialAndReadDoesNotQuerySupplier() throws Exception {
        long id=f.create(1,7,"UPLOAD","serial",List.of(70),0,null);f.notice(id,"OTHER-SN");
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox",Integer.class)).isEqualTo(1);
        int calls=f.totalCalls();assertThat(f.readReport(1,7,id,"SIMPLE")).isNull();assertThat(f.totalCalls()).isEqualTo(calls);
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_measurement_report_job",Integer.class)).isEqualTo(1);
    }
    @Test void existingCallbackControllerBindsActualHttpRoutesAndPersistsWithoutLoginToken() throws Exception {
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(f.callbacks).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v2-pass/guard/report/notice")
                .contentType("application/json").content("{\"serialNo\":\"TEST-SN\",\"reportId\":\"FIXTURE-REPORT\",\"type\":1}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.flag").value(true));
        assertThat(f.db.queryForObject("SELECT COUNT(*) FROM guard_callback_inbox",Integer.class)).isEqualTo(1);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2-pass/guard/report/notice"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isMethodNotAllowed());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v2-pass/guard/report/notice")
                .contentType("application/json").content("{\"serialNo\":\"TEST-SN\",\"reportId\":\"FIXTURE-REPORT\",\"type\":9}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    }
    @Test void currentFlatSignerExplicitlyCannotSignHeartArray() {
        var signer=new TrialZhongwuyunSigner("fixture-ak","fixture-sk",Clock.systemUTC(),()->"fixture-nonce");
        assertThatThrownBy(()->signer.sign("POST","/openapi/v2/monitor/upload","{\"heart_data\":[65,66],\"reportId\":\"TEST\"}".getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("试验签名生成失败");
    }

    static class Fixture implements AutoCloseable {
        final ObjectMapper json=new ObjectMapper();final JdbcTemplate db;
        final HttpServer server;final String base;
        final Map<String,List<JsonNode>> requests=new java.util.concurrent.ConcurrentHashMap<>();
        boolean reportReady=true,rejectCommand=false;
        final GuardReportCallbackController callbacks;
        Fixture() throws Exception {
            var source=new DriverManagerDataSource("jdbc:h2:mem:measurement_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
            db=new JdbcTemplate(source);
            String ddl=Files.readString(Path.of("../sql/mysql/guard_measurement_design.sql"));
            ddl=ddl.replaceAll("(?m)^--.*$","").replaceAll(" CHARACTER SET ascii COLLATE ascii_bin","")
                    .replaceAll("(?m)^ KEY [^\n]+\n","").replaceAll("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","")
                    .replaceAll("\\bJSON\\b","LONGTEXT").replaceAll(",\\s*\\)",")");
            // H2 stores JSON as a quoted string; this prototype intentionally substitutes LONGTEXT.
            ddl=ddl.replace(" JSON "," LONGTEXT ");
            for(String sql:ddl.split(";")) if(!sql.isBlank()) db.execute(sql);
            String callback=Files.readString(Path.of("../sql/mysql/guard_callback_inbox.sql"));
            callback=callback.replaceAll("(?m)^--.*$","").replaceAll(" CHARACTER SET ascii COLLATE ascii_bin","")
                    .replace("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci","");
            db.execute(callback);
            db.update("INSERT INTO guard_measurement_binding(tenant_id,owner_member_id,subject_member_id,iot_device_id,connection_id,serial_no,enabled,create_time) VALUES(1,7,7,91,5,'TEST-SN',1,CURRENT_TIMESTAMP)");
            callbacks=new GuardReportCallbackController(new GuardCallbackInbox(source),json);
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/",e->{
                String path=e.getRequestURI().getPath();JsonNode body=json.readTree(e.getRequestBody().readAllBytes());
                requests.computeIfAbsent(path,k->new java.util.concurrent.CopyOnWriteArrayList<>()).add(body);
                String report=body.path("reportId").asText();Map<String,Object> out;
                if(!"fixture-only-not-vendor-signature".equals(e.getRequestHeaders().getFirst("X-Signature"))) out=Map.of("code",401,"flag",false);
                else if(path.endsWith("result")) {
                    if(!reportReady) out=Map.of("code",205,"flag",false);
                    else {var data=new LinkedHashMap<String,Object>();data.put("report_id",report);data.put("average_heart_rate",Map.of("value",71));
                        if(path.contains("ext-detail")) data.put("extra_metric",Map.of("value","fixture"));
                        out=Map.of("code",200,"flag",true,"data",data);}
                } else if(rejectCommand) out=Map.of("code",500,"flag",false);
                else out=Map.of("code",200,"flag",true,"data",Map.of("reportId",report,"serialNo","TEST-SN","status",1));
                byte[] bytes=json.writeValueAsBytes(out);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);e.close();
            });server.start();base="http://127.0.0.1:"+server.getAddress().getPort();
        }
        int totalCalls(){return requests.values().stream().mapToInt(List::size).sum();}
        JsonNode call(String path,Map<String,Object> body) throws Exception {
            var request=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(3)).header("Content-Type","application/json")
                    .header("X-Signature","fixture-only-not-vendor-signature").POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
            return json.readTree(HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString()).body());
        }
        long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();db.update(c->{var st=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)st.setObject(i+1,args[i]);return st;},keys);return keys.getKey().longValue();}
        String sha(String input)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));}
        String report(long id){return db.queryForObject("SELECT report_id FROM guard_measurement WHERE id=?",String.class,id);}
        void owned(long tenant,long member,long id){if(db.queryForObject("SELECT COUNT(*) FROM guard_measurement WHERE id=? AND tenant_id=? AND owner_member_id=?",Integer.class,id,tenant,member)!=1)throw new IllegalArgumentException("not owned");}
        long create(long tenant,long member,String mode,String key,List<? extends Number> samples,int frq,Profile profile)throws Exception {
            if(frq!=0&&frq!=1)throw new IllegalArgumentException("frequency");
            if(mode.equals("UPLOAD")&&(samples==null||samples.isEmpty()||samples.size()>10000||samples.stream().anyMatch(x->x==null||!Double.isFinite(x.doubleValue())||x.doubleValue()<0)))throw new IllegalArgumentException("samples");
            if(db.queryForObject("SELECT COUNT(*) FROM guard_measurement_binding WHERE tenant_id=? AND owner_member_id=? AND enabled=1",Integer.class,tenant,member)!=1)throw new IllegalArgumentException("binding missing");
            String hash=sha(json.writeValueAsString(Arrays.asList(mode,samples,frq,profile)));
            var old=db.queryForList("SELECT request_sha256,measurement_id,state FROM guard_measurement_command WHERE tenant_id=? AND member_id=? AND command_kind=? AND request_key=?",tenant,member,mode,key);
            if(!old.isEmpty()) {var r=old.get(0);if(!hash.equals(r.get("REQUEST_SHA256")))throw new IllegalArgumentException("idempotency conflict");if(!"SUCCEEDED".equals(r.get("STATE")))throw new IllegalStateException("command pending");return ((Number)r.get("MEASUREMENT_ID")).longValue();}
            if(mode.equals("DEVICE")&&db.queryForObject("SELECT COUNT(*) FROM guard_measurement_device_slot WHERE tenant_id=? AND iot_device_id=91",Integer.class,tenant)>0)throw new IllegalStateException("device busy");
            String report="G"+UUID.randomUUID().toString().replace("-","").substring(0,30);
            long id=insert("INSERT INTO guard_measurement(tenant_id,owner_member_id,subject_member_id,binding_id,iot_device_id,connection_id,serial_no,report_id,source_type,state,profile_version,age,gender,height_cm,weight_kg,bmi,create_time,update_time) VALUES(?,?,?,1,91,5,'TEST-SN',?,?,?, ?,?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",tenant,member,member,report,mode,"STARTING",profile==null?0:1,profile==null?null:profile.age(),profile==null?null:profile.gender(),profile==null?null:profile.height(),profile==null?null:profile.weight(),profile==null?null:profile.bmi());
            insert("INSERT INTO guard_measurement_command(tenant_id,member_id,command_kind,request_key,request_sha256,measurement_id,state,create_time,update_time) VALUES(?,?,?,?,?,?,'PROCESSING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",tenant,member,mode,key,hash,id);
            if(mode.equals("DEVICE"))db.update("INSERT INTO guard_measurement_device_slot VALUES(?,91,?,CURRENT_TIMESTAMP)",tenant,id);
            var body=new LinkedHashMap<String,Object>();body.put("serialNo","TEST-SN");body.put("reportId",report);
            if(mode.equals("UPLOAD")){String raw=json.writeValueAsString(samples);db.update("INSERT INTO guard_measurement_upload VALUES(?,?,?,?,?,NULL,?,CURRENT_TIMESTAMP)",id,tenant,raw,samples.size(),frq,sha(raw));body.put("heart_data",samples);body.put("frq",frq);}
            JsonNode response=call(mode.equals("UPLOAD")?"/openapi/v2/monitor/upload":"/openapi/v2/monitoring/start",body);
            if(response.path("code").asInt()!=200||!response.path("flag").asBoolean()) {db.update("UPDATE guard_measurement SET state='UNKNOWN' WHERE id=?",id);db.update("UPDATE guard_measurement_command SET state='UNKNOWN' WHERE measurement_id=?",id);throw new IllegalStateException("unknown command");}
            db.update("UPDATE guard_measurement SET state=? WHERE id=?",mode.equals("DEVICE")?"MONITORING":"PROCESSING",id);
            db.update("UPDATE guard_measurement_command SET state='SUCCEEDED' WHERE measurement_id=?",id);pending(id,"SIMPLE",0);return id;
        }
        void pending(long id,String kind,int version){if(db.queryForObject("SELECT COUNT(*) FROM guard_measurement_report WHERE measurement_id=? AND report_kind=? AND profile_version=?",Integer.class,id,kind,version)>0)return;
            db.update("INSERT INTO guard_measurement_report(tenant_id,measurement_id,report_kind,profile_version,state,update_time) VALUES(1,?,?,?,'PENDING',CURRENT_TIMESTAMP)",id,kind,version);
            db.update("INSERT INTO guard_measurement_report_job(tenant_id,measurement_id,report_kind,profile_version,state,next_run_at,create_time,update_time) VALUES(1,?,?,?,'PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",id,kind,version);}
        void notice(long id,String serial)throws Exception {callbacks.notice(new GuardReportCallbackController.Notice(serial,report(id),1));}
        boolean fetch(long id,String kind,int version)throws Exception {
            var response=call(kind.equals("SIMPLE")?"/openapi/v3/monitor/simple-result":"/openapi/v3/monitor/ext-detail-result",Map.of("serialNo","TEST-SN","reportId",report(id)));
            if(response.path("code").asInt()==205){db.update("UPDATE guard_measurement_report_job SET attempt_count=attempt_count+1 WHERE measurement_id=? AND report_kind=?",id,kind);return false;}
            if(response.path("code").asInt()!=200||!response.path("flag").asBoolean()||!report(id).equals(response.path("data").path("report_id").asText()))throw new IllegalStateException("invalid report");
            String raw=response.toString(),data=response.path("data").toString();
            db.update("UPDATE guard_measurement_report SET state='READY',raw_response=?,report_data=?,payload_sha256=?,ready_at=CURRENT_TIMESTAMP WHERE measurement_id=? AND report_kind=? AND profile_version=?",raw,data,sha(raw),id,kind,version);
            db.update("UPDATE guard_measurement_report_job SET state='DONE' WHERE measurement_id=? AND report_kind=? AND profile_version=?",id,kind,version);return true;
        }
        void supplement(long id)throws Exception {if(db.queryForObject("SELECT COUNT(*) FROM guard_measurement_report WHERE measurement_id=? AND report_kind='SIMPLE' AND state='READY'",Integer.class,id)!=1)throw new IllegalStateException("simple not ready");
            var row=db.queryForMap("SELECT age,gender,height_cm,weight_kg,bmi FROM guard_measurement WHERE id=?",id);if(row.get("AGE")==null)throw new IllegalArgumentException("profile missing");
            var body=new LinkedHashMap<String,Object>();body.put("serialNo","TEST-SN");body.put("reportId",report(id));body.put("age",row.get("AGE"));body.put("gender",row.get("GENDER").toString());
            for(var key:Map.of("height","HEIGHT_CM","weight","WEIGHT_KG","bmi","BMI").entrySet())body.put(key.getKey(),new BigDecimal(row.get(key.getValue()).toString()).stripTrailingZeros().toPlainString());
            var response=call("/openapi/v3/monitor/supplement-user-info",body);if(response.path("code").asInt()!=200)throw new IllegalStateException("supplement not confirmed");pending(id,"DETAIL",1);
        }
        JsonNode readReport(long tenant,long member,long id,String kind)throws Exception {owned(tenant,member,id);var rows=db.queryForList("SELECT report_data FROM guard_measurement_report WHERE measurement_id=? AND tenant_id=? AND report_kind=? AND state='READY' ORDER BY profile_version DESC",id,tenant,kind);return rows.isEmpty()?null:json.readTree(rows.get(0).get("REPORT_DATA").toString());}
        void stop(long tenant,long member,long id)throws Exception {owned(tenant,member,id);var row=db.queryForMap("SELECT source_type,state FROM guard_measurement WHERE id=?",id);if(!"DEVICE".equals(row.get("SOURCE_TYPE")))throw new IllegalArgumentException("upload has no hardware task");if(Set.of("STOPPED","COMPLETED").contains(row.get("STATE")))return;
            var response=call("/openapi/v2/monitoring/stop",Map.of("serialNo","TEST-SN","reportId",report(id)));if(!response.path("flag").asBoolean())throw new IllegalStateException("stop unknown");db.update("UPDATE guard_measurement SET state='STOPPED' WHERE id=?",id);db.update("DELETE FROM guard_measurement_device_slot WHERE measurement_id=?",id);}
        public void close(){server.stop(0);}
    }
}
