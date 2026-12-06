package cn.iocoder.yudao.module.iot.core.thirdparty;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.*;

/**
 * 及时优适配器转换单测（补齐 P1 Javadoc 声明的 JsyIotAdapterTest；设计稿 §6.3）：
 * 覆盖正常转换、SN/事件类型不一致拒绝、非法数值字段丢弃不整条拒收、recordId 超长截断、来源时间解析失败容错。
 */
class JsyIotAdapterTest {

    private static final String SN = "2604701A00674";
    private final JsyIotAdapter adapter = new JsyIotAdapter();

    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void convertsTrainingEvent() throws Exception {
        var obs = adapter.convert("TRAINING", SN, body("""
                {"eventId":"e1","eventType":"TRAINING","deviceSn":"%s","recordId":123456,
                 "uploadMethod":2,"occurredTime":"2026-11-23 14:30:00",
                 "data":{"mobile":"13800138000","userName":"张三","pressure":180,"duration":15,
                         "mode":"智能","program":"方案2","state":"OK",
                         "startTime":"2026-11-23 14:15:00","endTime":"2026-11-23 14:30:00"}}""".formatted(SN)));
        assertThat(obs).isPresent();
        var observation = obs.get();
        assertThat(observation.deviceId()).isEqualTo(SN);
        assertThat(observation.reportId()).isEqualTo("123456");
        assertThat(observation.properties())
                .containsEntry("pressure", 180.0).containsEntry("trainDuration", 15.0)
                .containsEntry("mode", "智能").containsEntry("trainState", "OK")
                .containsEntry("uploadMethod", 2.0).containsKey("sourceTimestamp");
        // 2026-11-24 保留字修正：供应商 duration/state 映射为 trainDuration/trainState，原键不得出现
        assertThat(observation.properties()).doesNotContainKeys("duration", "state");
        // Q7 隐私红线：mobile/userName 不得进入 properties
        assertThat(observation.properties()).doesNotContainKeys("mobile", "userName");
        assertThat(observation.sourceTimestamp()).isPositive();
    }

    @Test
    void convertsBpHrEvent() throws Exception {
        var obs = adapter.convert("BP_HR", SN, body("""
                {"eventId":"e2","eventType":"BP_HR","deviceSn":"%s","recordId":789,
                 "uploadMethod":1,"occurredTime":"2026-11-23 09:00:00",
                 "data":{"sbpLeft":120,"dbpLeft":80,"sbpRight":118,"dbpRight":79,
                         "heartRate":72,"measureTime":"2026-11-23 09:00:00"}}""".formatted(SN)));
        assertThat(obs).isPresent();
        assertThat(obs.get().properties())
                .containsEntry("sbpLeft", 120.0).containsEntry("dbpLeft", 80.0)
                .containsEntry("heartRate", 72.0).containsKey("measureTime");
    }

    @Test
    void rejectsDeviceSnMismatch() {
        assertThatThrownBy(() -> adapter.convert("TRAINING", SN,
                body("{\"deviceSn\":\"OTHER\",\"eventType\":\"TRAINING\",\"data\":{}}")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("设备与订阅不一致");
    }

    @Test
    void rejectsEventTypeMismatch() {
        assertThatThrownBy(() -> adapter.convert("BP_HR", SN,
                body("{\"deviceSn\":\"" + SN + "\",\"eventType\":\"TRAINING\",\"data\":{}}")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("事件类型");
    }

    @Test
    void dropsIllegalFieldsWithoutRejectingWholeRecord() throws Exception {
        var obs = adapter.convert("BP_HR", SN, body("""
                {"deviceSn":"%s","eventType":"BP_HR","recordId":1,
                 "data":{"sbpLeft":-5,"heartRate":72,"dbpLeft":"not-a-number","measureTime":"bad-time"}}""".formatted(SN)));
        // -5 与非数值被丢弃；合法字段保留；时间解析失败不拒收
        assertThat(obs).isPresent();
        assertThat(obs.get().properties()).containsEntry("heartRate", 72.0);
        assertThat(obs.get().properties()).doesNotContainKeys("sbpLeft", "dbpLeft");
        assertThat(obs.get().sourceTimestamp()).isZero();
        assertThat(obs.get().properties()).doesNotContainKey("sourceTimestamp");
    }

    @Test
    void overlongRecordIdIsBlankedNotTruncated() throws Exception {
        String longId = "x".repeat(40);
        var obs = adapter.convert("BP_HR", SN, body("""
                {"deviceSn":"%s","eventType":"BP_HR","recordId":"%s","data":{"heartRate":72}}""".formatted(SN, longId)));
        assertThat(obs).isPresent();
        assertThat(obs.get().reportId()).isEmpty();
        assertThat(obs.get().properties()).doesNotContainKey("recordId");
    }
}
