package cn.iocoder.yudao.module.iot.core.thirdparty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * [IOT-DEPLOY] owner=iot-core; modes=integrated,standalone.
 * 及时优（JSY）开放平台固定协议适配；不依赖 IoT server，不实现 MQTT SPI（及时优是 HTTP 回调通道，无 topic 语义）。
 * 依赖：供应商文档 jsy-open-platform-api-lite v1.0 §6.4 推送载荷；复用 {@link ZhongwuyunIotAdapter.Observation} 标准观测模型。
 * 状态：纯转换无副作用；TD 主时间沿用接收时间（与中物云一致），来源时间存 sourceTimestamp 属性，不伪装事件时间入库。
 * 隐私：mobile/userName 是当次使用人（可能非我方会员），一律不入 properties（Q7 定案）；原文归档脱敏在 server 处理链执行。
 * 幂等：本类不做幂等；eventId/recordId 幂等由 server 处理链外置 Redis 保证。
 * 验证：JsyIotAdapterTest（core 单测）+ 设计稿 §11.1 模拟回调验收。
 */
public class JsyIotAdapter {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** 供应商时间格式（东八区，Q8 定案 GMT+8）。 */
    private static final DateTimeFormatter SOURCE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("GMT+8"));
    public static final Set<String> EVENT_TYPES = Set.of("TRAINING", "BP_HR");

    /**
     * 将及时优回调载荷转换为标准观测模型。
     *
     * @param eventType        请求头事件类型（TRAINING/BP_HR）
     * @param expectedDeviceSn 名单准入的设备 SN（externalDeviceId）
     * @param body             回调原始 JSON 字节
     * @return 观测模型；无有效业务字段时返回 empty（不整条拒收非法可选字段）
     */
    public Optional<ZhongwuyunIotAdapter.Observation> convert(
            String eventType, String expectedDeviceSn, byte[] body) throws Exception {
        if (expectedDeviceSn == null || !expectedDeviceSn.matches("[A-Za-z0-9_.:-]{1,128}")) {
            throw new IllegalArgumentException("设备SN格式不正确");
        }
        if (!EVENT_TYPES.contains(eventType)) {
            return Optional.empty();
        }
        if (body.length > 65536) {
            throw new IllegalArgumentException("供应商消息过大");
        }
        JsonNode event = JSON.readTree(body);
        if (event == null || !expectedDeviceSn.equals(event.path("deviceSn").asText())) {
            throw new IllegalArgumentException("消息设备与订阅不一致");
        }
        if (!eventType.equals(event.path("eventType").asText())) {
            throw new IllegalArgumentException("事件类型与请求头不一致");
        }
        JsonNode data = event.path("data");
        if (!data.isObject()) return Optional.empty();

        Map<String, Object> values = new LinkedHashMap<>();
        if ("TRAINING".equals(eventType)) {
            number(data, values, "pressure");
            // 2026-11-24 供应商字段 duration/state 映射为 trainDuration/trainState：
            // 归一化列名 duration/state 撞 TDengine 保留字（模拟验收缺陷修正），模板标识符同步改名。
            number(data, values, "duration", "trainDuration");
            text(data, values, "mode");
            text(data, values, "program");
            text(data, values, "state", "trainState");
            text(data, values, "startTime");
            text(data, values, "endTime");
        } else {
            number(data, values, "sbpLeft");
            number(data, values, "dbpLeft");
            number(data, values, "sbpRight");
            number(data, values, "dbpRight");
            number(data, values, "heartRate");
            text(data, values, "measureTime");
        }
        // 公共字段：上报方式（1=WiFi 直连，2=蓝牙代理）；mobile/userName 不入 properties（Q7）。
        number(event, values, "uploadMethod");
        String recordId = event.path("recordId").asText("");
        if (!recordId.isBlank() && recordId.length() <= 31) {
            values.put("recordId", recordId);
        }
        if (values.isEmpty()) return Optional.empty();

        // 来源时间：TRAINING 取 occurredTime，BP_HR 取 data.measureTime；解析失败不拒收整条。
        String sourceTimeText = "TRAINING".equals(eventType)
                ? event.path("occurredTime").asText("") : data.path("measureTime").asText("");
        long sourceTimestamp = parseSourceTime(sourceTimeText);
        if (sourceTimestamp > 0) {
            values.put("sourceTimestamp", Long.toString(sourceTimestamp));
        }
        // TD 主时间沿用接收时间（与中物云一致）；Observation.sourceTimestamp 保留来源时间供业务使用。
        return Optional.of(new ZhongwuyunIotAdapter.Observation(
                expectedDeviceSn, recordId.length() <= 31 ? recordId : "",
                sourceTimestamp, Map.copyOf(values)));
    }

    private static long parseSourceTime(String text) {
        if (text == null || text.isBlank()) return 0;
        try {
            return SOURCE_TIME.parse(text.trim(), Instant::from).toEpochMilli();
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    /** 数值校验沿用中物云 number() 模式：finite、≥0、上限；非法字段丢弃不整条拒收。 */
    private static void number(JsonNode node, Map<String, Object> target, String name) {
        number(node, target, name, name);
    }

    /** 带目标键重载：供应商字段名 → 物模型标识符（用于避开 TDengine 保留字，如 duration→trainDuration）。 */
    private static void number(JsonNode node, Map<String, Object> target, String name, String targetKey) {
        JsonNode value = node.path(name);
        if (value.isNumber()
                && Double.isFinite(value.asDouble())
                && value.asDouble() >= 0
                && value.asDouble() <= Integer.MAX_VALUE) {
            target.put(targetKey, value.asDouble());
        }
    }

    private static void text(JsonNode node, Map<String, Object> target, String name) {
        text(node, target, name, name);
    }

    private static void text(JsonNode node, Map<String, Object> target, String name, String targetKey) {
        JsonNode value = node.path(name);
        if (value.isTextual() && !value.asText().isBlank() && value.asText().length() <= 255) {
            target.put(targetKey, value.asText());
        }
    }
}