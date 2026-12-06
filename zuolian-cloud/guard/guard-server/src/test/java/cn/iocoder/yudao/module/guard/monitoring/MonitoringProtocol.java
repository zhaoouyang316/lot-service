package cn.iocoder.yudao.module.guard.monitoring;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;

/** 本次试验只接受明确设备、明确报告的实时数据，保留供应商字段原名。 */
public final class MonitoringProtocol {
    private MonitoringProtocol() { }
    /** 用户确认测试报告仅支持 HTTP；精确匹配测试域名，保留原始路径和编码后的查询参数。 */
    public static URI normalizeReportUrl(String value) {
        URI uri = URI.create(value);
        if ("healthtest.woosleep.cn".equalsIgnoreCase(uri.getHost())
                && "https".equalsIgnoreCase(uri.getScheme())) {
            return URI.create("http" + value.substring(uri.getScheme().length()));
        }
        return uri;
    }
    public static boolean hasUsableReportUrl(JsonNode data) {
        if (!data.path("reportUrl").isTextual() || data.path("reportUrl").asText().isBlank()) { return false; }
        try {
            URI uri = normalizeReportUrl(data.path("reportUrl").asText());
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && !uri.getHost().isBlank() && uri.getUserInfo() == null;
        } catch (IllegalArgumentException ex) { return false; }
    }
    public static String topic(String deviceId) {
        if (deviceId == null || !deviceId.matches("[A-Za-z0-9_.:-]{1,128}")) {
            throw new IllegalArgumentException("需要明确 deviceId，禁止通配订阅");
        }
        return "v1/monitor/devices/" + deviceId + "/stream";
    }
    public static boolean isCurrentVital(String topic, String deviceId, String reportId, JsonNode message) {
        return isCurrentEvent(topic, deviceId, reportId, "VITAL_DATA", message)
                && message.path("payload").isObject();
    }
    public static boolean isCurrentEvent(String topic, String deviceId, String reportId,
                                         String eventType, JsonNode message) {
        return topic(deviceId).equals(topic) && eventType.equals(message.path("msgType").asText())
                && deviceId.equals(message.path("deviceId").asText())
                && reportId.equals(message.path("reportId").asText());
    }
    public static boolean startAccepted(JsonNode response, String reportId) {
        int status = response.path("data").path("status").asInt(-1);
        return "200".equals(response.path("code").asText()) && response.path("flag").asBoolean(false)
                && reportId.equals(response.path("data").path("reportId").asText())
                && (status == 1 || status == 2);
    }
}
