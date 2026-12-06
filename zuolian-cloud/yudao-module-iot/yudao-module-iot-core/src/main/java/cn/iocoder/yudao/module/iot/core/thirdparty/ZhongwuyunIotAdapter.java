package cn.iocoder.yudao.module.iot.core.thirdparty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.*;

/** 中物云固定协议适配；不依赖 IoT server，不根据未经确认的消息动态猜测物模型。 */
public class ZhongwuyunIotAdapter {
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Observation(
            String deviceId,
            String reportId,
            long sourceTimestamp,
            Map<String, Object> properties) {}

    public Optional<Observation> convert(String topic, String expectedDeviceId, byte[] body)
            throws Exception {
        if (expectedDeviceId == null
                || !expectedDeviceId.matches("[A-Za-z0-9_.:-]{1,128}")
                || !topic.equals("v1/monitor/devices/" + expectedDeviceId + "/stream")) {
            throw new IllegalArgumentException("Topic与配置设备不一致");
        }
        if (body.length > 65536) {
            throw new IllegalArgumentException("供应商消息过大");
        }
        JsonNode event = JSON.readTree(body);
        if (event == null || !expectedDeviceId.equals(event.path("deviceId").asText())) {
            throw new IllegalArgumentException("消息设备与订阅不一致");
        }
        String type = event.path("msgType").asText();
        if (!Set.of("VITAL_DATA", "DEVICE_STATE").contains(type)) {
            return Optional.empty();
        }
        JsonNode payload = event.path("payload");
        if(!payload.isObject())return Optional.empty();
        boolean hasSourceTime=event.path("timestamp").isIntegralNumber()&&event.path("timestamp").canConvertToLong()&&event.path("timestamp").asLong()>0;
        long receivedOrSourceTime=hasSourceTime?event.path("timestamp").asLong():System.currentTimeMillis();
        String report=event.path("reportId").asText("");
        if(report.length()>31)report=""; // Raw frame is retained by the realtime envelope; invalid optional metadata is not a whole-frame rejection.
        Map<String, Object> values = new LinkedHashMap<>();
        if ("VITAL_DATA".equals(type)) {
            number(payload, values, "heartRate", false);
            number(payload, values, "breathRate", false);
            number(payload, values, "progress", true);
            // 供应商文档拼写为 bodyMontion；保留原字段，不擅自解释为次数或医学风险。
            number(payload, values, "bodyMontion", false);
            if(values.isEmpty())return Optional.empty();
        } else {
            JsonNode state = payload.path("state");
            if (!state.isIntegralNumber() || !Set.of(1, 3, 4, 5, 6, 9).contains(state.asInt())) {
                return Optional.empty();
            }
            values.put("vendorState", state.asInt());
            if (state.asInt() == 3 || state.asInt() == 4) {
                values.put("inBed", state.asInt() == 4);
            }
        }
        if (!report.isBlank()) {
            values.put("reportId", report);
        }
        // 当前IoT历史主时间为接收时间；另外保留来源时间，不伪装成已支持事件时间入库。
        if(hasSourceTime)values.put("sourceTimestamp", Long.toString(event.path("timestamp").asLong()));
        return Optional.of(
                new Observation(
                        expectedDeviceId,
                        report,
                        receivedOrSourceTime,
                        Map.copyOf(values)));
    }

    private static void number(
            JsonNode payload, Map<String, Object> target, String name, boolean percentage) {
        JsonNode value = payload.path(name);
        if (value.isNumber()
                && Double.isFinite(value.asDouble())
                && value.asDouble() >= 0
                && value.asDouble() <= (percentage ? 100 : Integer.MAX_VALUE)) {
            target.put(name, value.asDouble());
        }
    }

    /** 历史协议测试的兼容入口。产品生成/采集必须按分类选择枚举模板。 */
    public List<Map<String, Object>> thingModelTemplate() {
        return IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD.definitions();
    }
}
