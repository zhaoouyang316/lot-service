package cn.iocoder.yudao.module.iot.core.thirdparty.yunfan;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link YunfanRuidaIotAdapter} 的单元测试（纯 Java，无 Spring 上下文）。
 *
 * <p>覆盖：全属性字符串→数值/enum/struct 转换、未知/缺失字段、异常值丢弃不伪造（IOT-04）、
 * topic/设备/报文过大/JSON 非法拒绝、get/set 响应与非 post 返回 empty、接收时间不伪装事件时间。
 * 待实测项（fallStatus "100"、sound_switch 命名）以文字 0/1 与正文命名为准（02 §5），不以文档示例冒充已验证（IOT-17）。
 */
public class YunfanRuidaIotAdapterTest {

    private final YunfanRuidaIotAdapter adapter = new YunfanRuidaIotAdapter();
    private static final String IMEI = "860000000000001";
    private static final String TOPIC = "/Radar60FL/" + IMEI + "/sys/property/post";

    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static String post(String paramsJson) {
        return "{\"version\":\"1.0\",\"method\":\"post\",\"params\":" + paramsJson + "}";
    }

    private Map<String, Object> convertParams(String paramsJson) throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI, body(post(paramsJson)));
        assertTrue(obs.isPresent(), "应产出观测记录");
        return obs.get().properties();
    }

    // ===== 正常转换：各属性类型 =====

    @Test
    public void testConvert_allPropertyTypes() throws Exception {
        Map<String, Object> p = convertParams("{"
                + "\"online\":\"1\",\"heartBeat\":\"1\",\"someoneExists\":\"1\",\"motionStatus\":\"2\","
                + "\"movementSigns\":\"100\",\"fallStatus\":\"0\",\"fallPosition\":{\"x\":\"1\",\"y\":\"2\"},"
                + "\"residentStatus\":\"0\",\"askForHelp\":\"0\",\"installHeight\":\"250\",\"humanSwitch\":\"1\","
                + "\"fallSwitch\":\"1\",\"fallHeightThreshold\":\"50\",\"fallDuration\":\"10\","
                + "\"residentWarningDuration\":\"60\",\"residentWarningDurationSwitch\":\"1\",\"sound_switch\":\"1\","
                + "\"initFinish\":\"1\",\"hardwareModel\":\"FDV6-W\",\"firmwareVersionWiFi\":\"1.0.0\","
                + "\"firmwareVersion\":\"2.0.0\",\"firmwareVersionProduct\":\"3.0.0\"}");
        assertEquals(22, p.size(), "模板内 22 个属性全部转换");
        // enum → int
        assertEquals(1, p.get("online"));
        assertEquals(2, p.get("motionStatus"));
        assertEquals(0, p.get("fallStatus"));
        assertEquals(1, p.get("sound_switch"));
        // numeric → double（movementSigns 模板 dataType=double）
        assertEquals(100.0, p.get("movementSigns"));
        assertInstanceOf(Double.class, p.get("movementSigns"));
        // 配置 int 范围
        assertEquals(250, p.get("installHeight"));
        assertEquals(50, p.get("fallHeightThreshold"));
        assertEquals(10, p.get("fallDuration"));
        assertEquals(60, p.get("residentWarningDuration"));
        // struct {x,y}
        assertInstanceOf(Map.class, p.get("fallPosition"));
        Map<?, ?> fp = (Map<?, ?>) p.get("fallPosition");
        assertEquals(1, fp.get("x"));
        assertEquals(2, fp.get("y"));
        // text 保留
        assertEquals("FDV6-W", p.get("hardwareModel"));
        assertEquals("1.0.0", p.get("firmwareVersionWiFi"));
        assertEquals("2.0.0", p.get("firmwareVersion"));
        assertEquals("3.0.0", p.get("firmwareVersionProduct"));
    }

    @Test
    public void testConvert_stringToEnumInt() throws Exception {
        Map<String, Object> p = convertParams("{\"online\":\"0\",\"heartBeat\":\"1\",\"someoneExists\":\"0\",\"askForHelp\":\"1\"}");
        assertEquals(0, p.get("online"));
        assertEquals(1, p.get("heartBeat"));
        assertEquals(0, p.get("someoneExists"));
        assertEquals(1, p.get("askForHelp"));
        assertInstanceOf(Integer.class, p.get("online"));
    }

    @Test
    public void testConvert_movementSignsDouble() throws Exception {
        Map<String, Object> p = convertParams("{\"movementSigns\":\"55.5\"}");
        assertEquals(55.5, p.get("movementSigns"));
        assertInstanceOf(Double.class, p.get("movementSigns"));
    }

    @Test
    public void testConvert_fallPositionStruct() throws Exception {
        Map<String, Object> p = convertParams("{\"fallPosition\":{\"x\":\"120\",\"y\":\"340\"}}");
        Map<?, ?> fp = (Map<?, ?>) p.get("fallPosition");
        assertEquals(120, fp.get("x"));
        assertEquals(340, fp.get("y"));
    }

    @Test
    public void testConvert_observationImeiAndReceivedTime() throws Exception {
        long before = System.currentTimeMillis();
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI, body(post("{\"online\":\"1\"}")));
        long after = System.currentTimeMillis();
        assertTrue(obs.isPresent());
        assertEquals(IMEI, obs.get().imei(), "Observation.imei = 配置设备 IMEI");
        assertTrue(obs.get().receivedTime() >= before && obs.get().receivedTime() <= after,
                "FDV6-W 无设备时间戳 → receivedTime 用接收时间，不伪装事件时间");
    }

    // ===== 未知/缺失/异常值：丢弃不伪造（IOT-04 / IOT-18）=====

    @Test
    public void testConvert_unknownFieldIgnored() throws Exception {
        Map<String, Object> p = convertParams("{\"online\":\"1\",\"unmannedTime\":\"60\",\"TrackPointInfo\":{\"x\":\"1\",\"y\":\"2\"}}");
        assertEquals(1, p.size());
        assertEquals(1, p.get("online"));
        assertFalse(p.containsKey("unmannedTime"), "后续迭代字段一期不接，忽略");
        assertFalse(p.containsKey("TrackPointInfo"));
    }

    @Test
    public void testConvert_missingFieldsNotWritten() throws Exception {
        Map<String, Object> p = convertParams("{\"online\":\"1\"}");
        assertEquals(1, p.size());
        assertFalse(p.containsKey("fallStatus"));
        assertFalse(p.containsKey("heartBeat"));
    }

    @Test
    public void testConvert_invalidEnumDroppedNotFaked() throws Exception {
        // 协议示例 fallStatus "100" 为文档异常，以文字 0/1 为准（02 §5）；异常值丢弃不伪造
        Map<String, Object> p = convertParams("{\"fallStatus\":\"100\",\"online\":\"1\"}");
        assertFalse(p.containsKey("fallStatus"), "fallStatus=100 越界 → 丢弃");
        assertEquals(1, p.get("online"));
    }

    @Test
    public void testConvert_outOfRangeNumericDropped() throws Exception {
        Map<String, Object> p = convertParams("{\"installHeight\":\"999\",\"fallHeightThreshold\":\"10\",\"fallDuration\":\"10\"}");
        assertFalse(p.containsKey("installHeight"), "installHeight 999 > 300 → 丢弃");
        assertFalse(p.containsKey("fallHeightThreshold"), "fallHeightThreshold 10 < 30 → 丢弃");
        assertEquals(10, p.get("fallDuration"));
    }

    @Test
    public void testConvert_invalidNumericDropped() throws Exception {
        Map<String, Object> p = convertParams("{\"movementSigns\":\"abc\",\"online\":\"1\"}");
        assertFalse(p.containsKey("movementSigns"), "非数值字符串 → 丢弃该字段");
        assertEquals(1, p.get("online"));
    }

    @Test
    public void testConvert_invalidStructDropped() throws Exception {
        Map<String, Object> p = convertParams("{\"fallPosition\":{\"x\":\"1\"},\"online\":\"1\"}");
        assertFalse(p.containsKey("fallPosition"), "struct 缺 y → 丢弃");
        assertEquals(1, p.get("online"));
    }

    @Test
    public void testConvert_allInvalidReturnsEmpty() throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs =
                adapter.convert(TOPIC, IMEI, body(post("{\"fallStatus\":\"100\",\"installHeight\":\"999\",\"unknown\":\"1\"}")));
        assertTrue(obs.isEmpty(), "无任何有效模板字段 → empty，不入库");
    }

    // ===== 非上行上报：get/set 响应交下行服务，convert 返回 empty =====

    @Test
    public void testConvert_optGetResponseEmpty() throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI,
                body("{\"version\":\"1.0\",\"opt\":\"get\",\"res\":\"success\",\"params\":{\"online\":\"1\"}}"));
        assertTrue(obs.isEmpty(), "opt=get 响应由 YunfanCommandService 关联，convert 不处理");
    }

    @Test
    public void testConvert_optSetResponseEmpty() throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI,
                body("{\"version\":\"1.0\",\"opt\":\"set\",\"res\":\"success\",\"params\":{\"fallSwitch\":\"1\"}}"));
        assertTrue(obs.isEmpty());
    }

    @Test
    public void testConvert_methodGetEmpty() throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI,
                body("{\"version\":\"1.0\",\"method\":\"get\",\"params\":{\"key\":\"?\"}}"));
        assertTrue(obs.isEmpty(), "下行 get 非上行 → empty");
    }

    @Test
    public void testConvert_paramsNotObjectEmpty() throws Exception {
        Optional<YunfanRuidaIotAdapter.Observation> obs = adapter.convert(TOPIC, IMEI,
                body("{\"version\":\"1.0\",\"method\":\"post\",\"params\":\"x\"}"));
        assertTrue(obs.isEmpty());
    }

    // ===== 拒绝路径：topic/设备/报文过大/JSON 非法/版本不符 =====

    @Test
    public void testConvert_topicMismatchThrows() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.convert("/Radar60FL/999/sys/property/post", IMEI, body(post("{\"online\":\"1\"}"))));
        assertTrue(ex.getMessage().contains("Topic"));
    }

    @Test
    public void testConvert_imeiNullThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> adapter.convert(TOPIC, null, body(post("{\"online\":\"1\"}"))));
    }

    @Test
    public void testConvert_imeiInvalidFormatThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> adapter.convert(TOPIC, "bad imei!", body(post("{\"online\":\"1\"}"))));
    }

    @Test
    public void testConvert_bodyTooLargeThrows() {
        byte[] oversized = new byte[65537];
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.convert(TOPIC, IMEI, oversized));
        assertTrue(ex.getMessage().contains("过大"));
    }

    @Test
    public void testConvert_bodyNullThrows() {
        assertThrows(IllegalArgumentException.class, () -> adapter.convert(TOPIC, IMEI, null));
    }

    @Test
    public void testConvert_invalidJsonThrows() {
        assertThrows(Exception.class, () -> adapter.convert(TOPIC, IMEI, body("{invalid")));
    }

    @Test
    public void testConvert_versionMismatchThrows() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> adapter.convert(TOPIC, IMEI, body("{\"version\":\"2.0\",\"method\":\"post\",\"params\":{}}")));
        assertTrue(ex.getMessage().contains("版本"));
    }

    // ===== 阶段4：parseResponse 解析 get/set 应答（与 convert 互补，交 YunfanCommandService 关联）=====

    @Test
    public void testParseResponse_optGetSuccess() {
        Optional<YunfanRuidaIotAdapter.CommandResponse> resp = adapter.parseResponse(
                body("{\"version\":\"1.0\",\"opt\":\"get\",\"res\":\"success\",\"params\":{\"online\":\"1\"}}"));
        assertTrue(resp.isPresent());
        assertEquals("get", resp.get().opt());
        assertEquals("success", resp.get().res());
        assertTrue(resp.get().paramsJson().contains("online"));
    }

    @Test
    public void testParseResponse_optSetFail() {
        Optional<YunfanRuidaIotAdapter.CommandResponse> resp = adapter.parseResponse(
                body("{\"version\":\"1.0\",\"opt\":\"set\",\"res\":\"fail\",\"params\":{}}"));
        assertTrue(resp.isPresent());
        assertEquals("set", resp.get().opt());
        assertEquals("fail", resp.get().res());
    }

    @Test
    public void testParseResponse_missingParamsDefaultsEmptyObject() {
        Optional<YunfanRuidaIotAdapter.CommandResponse> resp = adapter.parseResponse(
                body("{\"version\":\"1.0\",\"opt\":\"set\",\"res\":\"success\"}"));
        assertTrue(resp.isPresent());
        assertEquals("{}", resp.get().paramsJson());
    }

    @Test
    public void testParseResponse_postNotResponseEmpty() {
        // 上行 post 无 opt 字段 → 非响应，empty（交 convert 投影）
        assertTrue(adapter.parseResponse(body(post("{\"online\":\"1\"}"))).isEmpty());
    }

    @Test
    public void testParseResponse_invalidJsonEmpty() {
        assertTrue(adapter.parseResponse(body("{invalid")).isEmpty());
    }

    @Test
    public void testParseResponse_nullOrOversizedEmpty() {
        assertTrue(adapter.parseResponse(null).isEmpty());
        assertTrue(adapter.parseResponse(new byte[65537]).isEmpty());
    }
}