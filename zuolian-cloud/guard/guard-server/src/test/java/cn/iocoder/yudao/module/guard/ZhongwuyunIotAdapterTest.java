package cn.iocoder.yudao.module.guard;

import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class ZhongwuyunIotAdapterTest {
    private final ZhongwuyunIotAdapter adapter = new ZhongwuyunIotAdapter();
    private static final String TOPIC = "v1/monitor/devices/TEST-275/stream";
    private static byte[] event(String type, String payload) {
        return ("{\"deviceId\":\"TEST-275\",\"reportId\":\"TEST-RPT\",\"timestamp\":1793232000000,\"msgType\":\""
                + type + "\",\"payload\":" + payload + "}").getBytes(StandardCharsets.UTF_8);
    }
    @Test void preservesDecimalsAndSourceTimeWithoutInventingMissingValues() throws Exception {
        var result = adapter.convert(TOPIC, "TEST-275", event("VITAL_DATA", "{\"heartRate\":70.5,\"breathRate\":18}")).orElseThrow();
        assertThat(result.properties()).containsEntry("heartRate", 70.5).containsEntry("breathRate", 18.0)
                .containsEntry("sourceTimestamp", "1793232000000").doesNotContainKeys("progress", "bodyMontion", "inBed");
    }
    @Test void validatesIdentityAndInvalidData() {
        assertThatThrownBy(() -> adapter.convert(TOPIC, "OTHER", event("VITAL_DATA", "{}"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.convert(TOPIC, "TEST-275", event("VITAL_DATA", "{\"heartRate\":-1,\"breathRate\":null}")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.convert(TOPIC, "TEST-275", new String(event("VITAL_DATA", "{}"), StandardCharsets.UTF_8)
                .replace("TEST-275", "OTHER").getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void distinguishesBedStateFromFaultAndOffline() throws Exception {
        assertThat(adapter.convert(TOPIC, "TEST-275", event("DEVICE_STATE", "{\"state\":4}")).orElseThrow().properties()).containsEntry("inBed", true);
        assertThat(adapter.convert(TOPIC, "TEST-275", event("DEVICE_STATE", "{\"state\":3}")).orElseThrow().properties()).containsEntry("inBed", false);
        for (int state : new int[]{5, 6, 9}) {
            assertThat(adapter.convert(TOPIC, "TEST-275", event("DEVICE_STATE", "{\"state\":" + state + "}")).orElseThrow().properties())
                    .containsEntry("vendorState", state).doesNotContainKey("inBed");
        }
        assertThat(adapter.convert(TOPIC, "TEST-275", event("COMPLETE_NOTICE", "{}"))).isEmpty();
    }
    @Test void preservesProgressAndVendorMotionWithoutInventingUnits() throws Exception {
        var result = adapter.convert(TOPIC, "TEST-275", event("VITAL_DATA", "{\"heartRate\":76,\"breathRate\":16,\"progress\":47,\"bodyMontion\":1}")).orElseThrow();
        assertThat(result.properties()).containsEntry("progress", 47.0).containsEntry("bodyMontion", 1.0);
        var invalid = adapter.convert(TOPIC, "TEST-275", event("VITAL_DATA", "{\"heartRate\":76,\"progress\":101,\"bodyMontion\":-1}")).orElseThrow();
        assertThat(invalid.properties()).doesNotContainKeys("progress", "bodyMontion");
        var partial = adapter.convert(TOPIC, "TEST-275", event("VITAL_DATA", "{\"progress\":0,\"bodyMontion\":0}")).orElseThrow();
        assertThat(partial.properties()).containsEntry("progress", 0.0).containsEntry("bodyMontion", 0.0).doesNotContainKeys("heartRate", "breathRate");
    }
    @Test void templateHasUniqueIdentifiersAndReadOnlyProperties() {
        var template = adapter.thingModelTemplate();
        assertThat(template).hasSize(8);
        assertThat(template.stream().map(x -> x.get("identifier"))).doesNotHaveDuplicates();
        assertThat(template).allSatisfy(x -> assertThat(((Map<?, ?>) x.get("property")).get("accessMode")).isEqualTo("r"));
    }
}
