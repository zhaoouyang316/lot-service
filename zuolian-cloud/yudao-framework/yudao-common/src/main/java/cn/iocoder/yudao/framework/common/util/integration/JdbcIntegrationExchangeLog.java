package cn.iocoder.yudao.framework.common.util.integration;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * [IOT-DEPLOY] Infrastructure only, no module implementation dependency. Each owner writes
 * its own table using an independent JDBC commit in integrated and standalone deployments.
 * Persist intent before external IO; never retry hardware commands when logging fails.
 */
public class JdbcIntegrationExchangeLog {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SECRET = Pattern.compile("(?i)(ak|sk|.*(authorization|password|passwd|secret|signature|token|app.?key|api.?key|x.?ak|cookie).*)" );
    private final DataSource source;
    private final String table;
    public record Entry(String id, long startedNanos) { }

    public JdbcIntegrationExchangeLog(DataSource source, String table) {
        if (!Set.of("guard_integration_exchange_log", "iot_integration_exchange_log").contains(table))
            throw new IllegalArgumentException("Unknown integration log owner");
        this.source = Objects.requireNonNull(source); this.table = table;
    }
    public Entry begin(String direction, String operation, String method, String path,
                       Long tenant, String serial, String report, String requestJson) {
        String id = UUID.randomUUID().toString().replace("-", "");
        String clean = sanitize(requestJson);
        try (Connection c = source.getConnection()) {
            c.setAutoCommit(true);
            try (PreparedStatement s = c.prepareStatement("INSERT INTO " + table
                    + " (id,direction,operation,http_method,endpoint,tenant_id,serial_no,report_id,request_json,state,started_at) VALUES (?,?,?,?,?,?,?,?,?,'PENDING',?)")) {
                s.setString(1,id); s.setString(2,direction); s.setString(3,operation); s.setString(4,method);
                s.setString(5,path); s.setObject(6,tenant); s.setString(7,limit(serial,128)); s.setString(8,limit(report,128));
                s.setString(9,clean); s.setTimestamp(10,Timestamp.from(Instant.now())); s.executeUpdate();
            }
            return new Entry(id,System.nanoTime());
        } catch (SQLException ex) { throw storageFailure(); }
    }
    public void complete(Entry entry, Integer httpStatus, String responseJson, String errorType) {
        String clean = sanitize(responseJson); String code = null;
        try { JsonNode body = JSON.readTree(clean); if (body != null && body.has("code")) code = body.path("code").asText(); }
        catch (Exception ignored) { }
        boolean accepted = httpStatus != null && httpStatus >= 200 && httpStatus < 300;
        if (code != null) accepted &= Set.of("0","200").contains(code);
        try { if (JSON.readTree(clean).path("flag").isBoolean()) accepted &= JSON.readTree(clean).path("flag").asBoolean(); }
        catch (Exception ignored) { }
        String state = errorType != null ? "ERROR" : accepted ? "SUCCESS" : "REJECTED";
        try (Connection c = source.getConnection()) {
            c.setAutoCommit(true);
            try (PreparedStatement s = c.prepareStatement("UPDATE " + table
                    + " SET response_json=?,http_status=?,business_code=?,state=?,error_type=?,duration_ms=?,finished_at=? WHERE id=? AND state='PENDING'")) {
                s.setString(1,clean); s.setObject(2,httpStatus); s.setString(3,limit(code,64)); s.setString(4,state);
                s.setString(5,limit(errorType,128)); s.setLong(6,Math.max(0,(System.nanoTime()-entry.startedNanos())/1_000_000));
                s.setTimestamp(7,Timestamp.from(Instant.now())); s.setString(8,entry.id());
                if (s.executeUpdate()!=1) throw storageFailure();
            }
        } catch (SQLException ex) { throw storageFailure(); }
    }
    public static String sanitize(String value) {
        if (value == null || value.isBlank()) return "null";
        try {
            JsonNode node = JSON.readTree(value);
            return JSON.writeValueAsString(redact(node));
        } catch (Exception ignored) {
            // Invalid/non-JSON bodies can contain arbitrary credential text. Keep fingerprint,
            // not plaintext; ordinary JSON report data is stored completely without truncation.
            try {
                String hash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                return "{\"nonJsonOmitted\":true,\"sha256\":\""+hash+"\",\"characters\":"+value.length()+"}";
            } catch (Exception impossible) { throw new IllegalStateException("Cannot fingerprint response"); }
        }
    }
    private static JsonNode redact(JsonNode node) {
        if (node instanceof ObjectNode object) {
            var names = new ArrayList<String>(); object.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                if (SECRET.matcher(name).matches()) object.put(name,"[REDACTED]");
                else object.set(name,redact(object.get(name)));
            }
        } else if (node instanceof ArrayNode array) {
            for (int i=0;i<array.size();i++) array.set(i,redact(array.get(i)));
        } else if (node != null && node.isTextual()) {
            return TextNode.valueOf(node.asText().replaceAll("(?i)([?&](?:ak|sk|token|secret|password|signature|appKey|appSecret|api_key|access_token)=)[^&#\\s]*", "$1[REDACTED]"));
        }
        return node;
    }
    private static String limit(String s,int max) { return s==null ? null : s.substring(0,Math.min(s.length(),max)); }
    private static IllegalStateException storageFailure() { return new IllegalStateException("交互记录保存失败，请核查原操作结果，勿重复下发命令"); }
}
