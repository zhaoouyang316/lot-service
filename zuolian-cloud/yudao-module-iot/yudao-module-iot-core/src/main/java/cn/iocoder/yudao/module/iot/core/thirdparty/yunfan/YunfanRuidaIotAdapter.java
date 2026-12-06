package cn.iocoder.yudao.module.iot.core.thirdparty.yunfan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 云帆瑞达 FDV6-W 协议适配（纯 Java，不依赖 iot-server，不实现 IotThirdPartyAdapter）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-core
 * modes: integrated, standalone
 * dependencies: 无（仅 Jackson）；跨模块仅被 YunfanCollector 调用
 * config: 无
 * state: 无状态
 * idempotency: 转换纯函数；去重在采集侧（SHA-256）
 * failure: topic/设备/报文过大/JSON 非法 → 抛 IllegalArgumentException 拒绝，不入库
 * verification: YunfanRuidaIotAdapterTest（各属性/字符串→数值/enum/struct/异常/topic）
 *
 * <p>产出自有 {@link Observation}（imei/receivedTime/properties），不复用中物云
 * {@code ZhongwuyunIotAdapter.Observation}（IOT-18 隔离）。FDV6-W 报文值均为字符串，
 * 按物模型类型转换；fallStatus 仅 0/1（协议示例 "100" 为文档异常，以文字为准，异常值丢弃不伪造）。
 * FDV6-W 无设备时间戳 → receivedTime 用接收时间（不伪装事件时间）；无报告号/快检概念.
 */
public class YunfanRuidaIotAdapter {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_BODY = 65536;

    /** 云帆自有观测记录（独立于中物云 Observation）. */
    public record Observation(String imei, long receivedTime, Map<String, Object> properties) {}

    /**
     * 云帆命令响应（get/set 应答，阶段4 下行关联）。opt=get/set，res=success/fail，paramsJson=响应 params 原文.
     * 与 Observation 互补：convert 处理上行 post 投影，parseResponse 处理下行应答（IOT-18 云帆自有）.
     */
    public record CommandResponse(String opt, String res, String paramsJson) {}

    public Optional<Observation> convert(String topic, String expectedImei, byte[] body) throws Exception {
        // 1. topic 校验：必须等于 /Radar60FL/{expectedImei}/sys/property/post
        if (expectedImei == null || !expectedImei.matches("[A-Za-z0-9_.:-]{1,128}")
                || !topic.equals("/Radar60FL/" + expectedImei + "/sys/property/post")) {
            throw new IllegalArgumentException("Topic与配置设备不一致");
        }
        // 2. body 大小校验
        if (body == null || body.length > MAX_BODY) {
            throw new IllegalArgumentException("供应商消息过大");
        }
        // 3. 解析 JSON，校验 version
        JsonNode root = JSON.readTree(body);
        if (root == null || !"1.0".equals(root.path("version").asText())) {
            throw new IllegalArgumentException("报文版本不符");
        }
        // 4. get/set 响应（opt）交下行服务关联；下行 get/set 非上行 → empty
        if (root.has("opt")) {
            return Optional.empty();
        }
        if (!"post".equals(root.path("method").asText())) {
            return Optional.empty();
        }
        JsonNode params = root.path("params");
        if (!params.isObject()) {
            return Optional.empty();
        }
        // 5. params → properties（仅模板内字段，未知忽略，IOT-18）
        Map<String, Object> values = new LinkedHashMap<>();
        enumInt(params, values, "online", Set.of(0, 1));
        enumInt(params, values, "heartBeat", Set.of(0, 1));
        enumInt(params, values, "someoneExists", Set.of(0, 1));
        enumInt(params, values, "motionStatus", Set.of(0, 1, 2));
        enumInt(params, values, "fallStatus", Set.of(0, 1));
        enumInt(params, values, "residentStatus", Set.of(0, 1));
        enumInt(params, values, "askForHelp", Set.of(0, 1));
        enumInt(params, values, "initFinish", Set.of(0, 1));
        enumInt(params, values, "humanSwitch", Set.of(0, 1));
        enumInt(params, values, "fallSwitch", Set.of(0, 1));
        enumInt(params, values, "residentWarningDurationSwitch", Set.of(0, 1));
        enumInt(params, values, "sound_switch", Set.of(0, 1));
        intRange(params, values, "installHeight", 0, 300);
        intRange(params, values, "fallHeightThreshold", 30, 100);
        intRange(params, values, "fallDuration", 0, 65535);
        intRange(params, values, "residentWarningDuration", 0, 65535);
        doubleRange(params, values, "movementSigns", 0, 100);
        text(params, values, "hardwareModel");
        text(params, values, "firmwareVersionWiFi");
        text(params, values, "firmwareVersion");
        text(params, values, "firmwareVersionProduct");
        structXY(params, values, "fallPosition");
        if (values.isEmpty()) {
            return Optional.empty();
        }
        // 6. receivedTime 用接收时间（FDV6-W 无设备时间戳）
        return Optional.of(new Observation(expectedImei, System.currentTimeMillis(), Map.copyOf(values)));
    }

    /**
     * 解析 get/set 响应报文（opt/res/params）；无 opt 字段（非响应）返回 empty，不抛异常.
     *
     * <p>阶段4：采集器对 convert 返回 empty 的报文调本方法，命中 opt 则交 YunfanCommandService.markResponse
     * 按 imei+opt 关联在途命令终态。响应解析失败（JSON 非法/过大）静默返回 empty（不阻断上行处理链）.
     */
    public Optional<CommandResponse> parseResponse(byte[] body) {
        if (body == null || body.length > MAX_BODY) {
            return Optional.empty();
        }
        try {
            JsonNode root = JSON.readTree(body);
            if (root == null || !root.has("opt")) {
                return Optional.empty();
            }
            String opt = root.path("opt").asText();
            String res = root.path("res").asText();
            JsonNode params = root.path("params");
            String paramsJson = params.isMissingNode() || params.isNull() ? "{}" : params.toString();
            return Optional.of(new CommandResponse(opt, res, paramsJson));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static void enumInt(JsonNode params, Map<String, Object> values, String id, Set<Integer> allowed) {
        JsonNode n = params.path(id);
        if (n.isMissingNode() || n.isNull()) return;
        Integer v = parseInt(n.asText());
        if (v != null && allowed.contains(v)) values.put(id, v);
    }

    private static void intRange(JsonNode params, Map<String, Object> values, String id, int min, int max) {
        JsonNode n = params.path(id);
        if (n.isMissingNode() || n.isNull()) return;
        Integer v = parseInt(n.asText());
        if (v != null && v >= min && v <= max) values.put(id, v);
    }

    private static void doubleRange(JsonNode params, Map<String, Object> values, String id, double min, double max) {
        JsonNode n = params.path(id);
        if (n.isMissingNode() || n.isNull()) return;
        try {
            double v = Double.parseDouble(n.asText().trim());
            if (v >= min && v <= max) values.put(id, v);
        } catch (NumberFormatException ignored) {
            // 转换失败丢弃该字段（不伪造，IOT-04）
        }
    }

    private static void text(JsonNode params, Map<String, Object> values, String id) {
        JsonNode n = params.path(id);
        if (n.isMissingNode() || n.isNull()) return;
        String s = n.asText();
        if (!s.isEmpty()) values.put(id, s);
    }

    private static void structXY(JsonNode params, Map<String, Object> values, String id) {
        JsonNode n = params.path(id);
        if (!n.isObject()) return;
        Integer x = parseInt(n.path("x").asText());
        Integer y = parseInt(n.path("y").asText());
        if (x != null && y != null && x >= 0 && x <= 65535 && y >= 0 && y <= 65535) {
            values.put(id, Map.of("x", x, "y", y));
        }
    }

    private static Integer parseInt(String s) {
        if (s == null) return null;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}