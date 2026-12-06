package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import cn.iocoder.yudao.module.iot.core.thirdparty.JsyIotAdapter;
import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 补偿调度器信封包装单测（设计稿 §6.6）：
 * 增量拉取的扁平记录 → 包装为回调事件信封 → 必须能被 JsyIotAdapter.convert 正常转换
 * （验证「补偿记录走与回调完全相同的处理链」的字段契约，无需 Spring 上下文）。
 */
class JsyCompensationSchedulerTest {

    private static JsonNode parse(String json) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
    }

    @Test
    void extractRecordsSupportsListAndArrayShapes() throws Exception {
        assertThat(JsyCompensationScheduler.extractRecords(parse("{\"list\":[{\"id\":1},{\"id\":2}]}"))).hasSize(2);
        assertThat(JsyCompensationScheduler.extractRecords(parse("[{\"id\":3}]"))).hasSize(1);
        assertThat(JsyCompensationScheduler.extractRecords(parse("{}"))).isEmpty();
        assertThat(JsyCompensationScheduler.extractRecords(null)).isEmpty();
    }

    @Test
    void trainingRecordWrapsAndConvertsThroughAdapter() throws Exception {
        JsonNode record = parse("""
                {"id":123456,"deviceSn":"2604701A00674","mobile":"13800138000","userName":"张三",
                 "uploadMethod":2,"pressure":180,"duration":15,
                 "startTime":"2026-11-23 10:15:00","endTime":"2026-11-23 10:30:00",
                 "mode":"智能","program":"方案2","state":"OK","createTime":"2026-11-23 10:30:05"}""");
        var envelope = JsyCompensationScheduler.buildEnvelope("TRAINING", "2604701A00674", record);
        byte[] bytes = envelope.toString().getBytes(StandardCharsets.UTF_8);

        // 信封结构
        assertThat(envelope.path("eventId").asText()).isEqualTo("inc-123456");
        assertThat(envelope.path("recordId").asText()).isEqualTo("123456");
        assertThat(envelope.path("deviceSn").asText()).isEqualTo("2604701A00674");
        assertThat(envelope.path("occurredTime").asText()).isEqualTo("2026-11-23 10:15:00");
        assertThat(envelope.path("data").path("mobile").asText()).isEqualTo("13800138000"); // 归档脱敏在处理链

        // 走真实适配器转换（与回调同一链路）
        var obs = new JsyIotAdapter().convert("TRAINING", "2604701A00674", bytes);
        assertThat(obs).isPresent();
        ZhongwuyunIotAdapter.Observation observation = obs.get();
        assertThat(observation.deviceId()).isEqualTo("2604701A00674");
        assertThat(observation.reportId()).isEqualTo("123456");
        assertThat(observation.properties()).containsEntry("pressure", 180.0).containsEntry("trainDuration", 15.0);
        assertThat(observation.properties()).containsEntry("trainState", "OK").containsEntry("uploadMethod", 2.0);
        assertThat(observation.properties()).containsKey("sourceTimestamp");
        // Q7：mobile/userName 不得进入 properties
        assertThat(observation.properties()).doesNotContainKeys("mobile", "userName");
    }

    @Test
    void bpHrRecordWrapsAndConvertsThroughAdapter() throws Exception {
        JsonNode record = parse("""
                {"id":789,"deviceSn":"2604701A00675","mobile":"13800138000",
                 "uploadMethod":1,"sbpLeft":120,"dbpLeft":80,"sbpRight":118,"dbpRight":79,
                 "heartRate":72,"measureTime":"2026-11-23 09:00:00","createTime":"2026-11-23 09:00:01"}""");
        var envelope = JsyCompensationScheduler.buildEnvelope("BP_HR", "2604701A00675", record);
        byte[] bytes = envelope.toString().getBytes(StandardCharsets.UTF_8);

        assertThat(envelope.path("occurredTime").asText()).isEqualTo("2026-11-23 09:00:00");

        var obs = new JsyIotAdapter().convert("BP_HR", "2604701A00675", bytes);
        assertThat(obs).isPresent();
        assertThat(obs.get().properties())
                .containsEntry("sbpLeft", 120.0).containsEntry("dbpLeft", 80.0)
                .containsEntry("sbpRight", 118.0).containsEntry("dbpRight", 79.0)
                .containsEntry("heartRate", 72.0);
        assertThat(obs.get().properties()).doesNotContainKeys("mobile", "userName");
    }

    @Test
    void numberMillisecondTimesAreNormalizedToStrings() throws Exception {
        // 2026-11-25 供应商时间约定：响应时间为毫秒 number——必须转字符串，否则适配器 text() 丢弃、游标错序
        JsonNode record = parse("""
                {"id":555,"deviceSn":"2604701A00674","uploadMethod":2,
                 "pressure":100,"duration":10,"mode":"auto","program":"P1","state":"OK",
                 "startTime":1795490000000,"endTime":1795490600000,"createTime":1795490601000}""");
        var envelope = JsyCompensationScheduler.buildEnvelope("TRAINING", "2604701A00674", record);
        assertThat(envelope.path("occurredTime").asText()).isEqualTo(JsyCompensationScheduler.formatTimeText(1795490000000L));
        assertThat(envelope.path("data").path("startTime").isTextual()).isTrue();
        assertThat(envelope.path("data").path("endTime").isTextual()).isTrue();

        var obs = new JsyIotAdapter().convert("TRAINING", "2604701A00674",
                envelope.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(obs).isPresent();
        assertThat(obs.get().properties()).containsEntry("trainDuration", 10.0);
        assertThat(obs.get().properties()).containsKey("startTime");
        assertThat(obs.get().sourceTimestamp()).isEqualTo(1795490000000L);
    }

    @Test
    void timeNormalizationAcceptsBothForms() {
        // number 毫秒
        assertThat(JsyCompensationScheduler.timeToMillisText("1795490000000")).isEqualTo(1795490000000L);
        // 字符串日期
        assertThat(JsyCompensationScheduler.timeToMillisText("2026-11-25 10:00:00")).isGreaterThan(0);
        // 非法值
        assertThat(JsyCompensationScheduler.timeToMillisText("bad")).isZero();
        assertThat(JsyCompensationScheduler.timeToMillisText("123")).isZero(); // 秒级/乱值不当游标
        assertThat(JsyCompensationScheduler.timeToMillisText(null)).isZero();
    }
}
