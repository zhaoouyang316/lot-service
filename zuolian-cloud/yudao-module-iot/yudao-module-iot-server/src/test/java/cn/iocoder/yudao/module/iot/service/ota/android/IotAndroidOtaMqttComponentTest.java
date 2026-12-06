package cn.iocoder.yudao.module.iot.service.ota.android;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link IotAndroidOtaMqttComponent} 的单元测试类
 *
 * 覆盖：上行 topic 的 deviceKey 解析（parseDeviceKey 静态方法，无需 Spring/MQTT 环境）
 */
public class IotAndroidOtaMqttComponentTest {

    @Test
    public void testParseDeviceKey() {
        assertEquals("dev001", IotAndroidOtaMqttComponent.parseDeviceKey("android/ota/dev001/progress"));
        // 带前缀（多级）时取倒数第二段
        assertEquals("dev002", IotAndroidOtaMqttComponent.parseDeviceKey("prod/android/ota/dev002/progress"));
    }

    @Test
    public void testParseDeviceKey_invalidTopic() {
        // 非 progress 结尾
        assertNull(IotAndroidOtaMqttComponent.parseDeviceKey("android/ota/dev001/upgrade"));
        // progress 非结尾
        assertNull(IotAndroidOtaMqttComponent.parseDeviceKey("android/ota/dev001/progress/x"));
        assertNull(IotAndroidOtaMqttComponent.parseDeviceKey(null));
        assertNull(IotAndroidOtaMqttComponent.parseDeviceKey(""));
    }

}
