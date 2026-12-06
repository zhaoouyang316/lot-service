package cn.iocoder.yudao.module.iot.api.guard;

import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDevicePropertyDO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * guard 设备快照 metrics 白名单单测（小程序展示设计 00 §4 B1，2026-11-24）：
 * 云帆 additive 分支放行上报字段集 9 字段（与物模型/TD 同源）；中物云键集与单位映射不变（IOT-18）。
 * 2026-12-02 维森 additive 分支：放行体征键集 6 字段（isBed/liquid/temperature + 心率/呼吸/体动），
 * 体温单位 °C；中物云/云帆键集互不交叉。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（纯静态方法，无 Spring 上下文）
 */
class IotGuardDeviceApiMetricsTest {

    @Test
    void yunfanAllowsReportIdentifiersOnly() {
        for (String key : IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.reportIdentifiers()) {
            assertTrue(IotGuardDeviceApiImpl.metricAllowed(key, true), key);
        }
        // 配置/信息字段与中物云键不放行
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("installHeight", true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("hardwareModel", true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("heartRate", true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("custom_protocol", true));
    }

    @Test
    void nonYunfanKeepsDefaultKeys() {
        for (String key : Set.of("heartRate", "breathRate", "bodyMontion", "progress", "inBed", "vendorState")) {
            assertTrue(IotGuardDeviceApiImpl.metricAllowed(key, false), key);
        }
        // 云帆字段不进中物云白名单（互不交叉，IOT-18）
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("movementSigns", false));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("fallStatus", false));
    }

    @Test
    void yunfanReportSetMatchesNineMonitorFields() {
        assertEquals(Set.of("online", "heartBeat", "someoneExists", "motionStatus", "movementSigns",
                "fallStatus", "fallPosition", "residentStatus", "askForHelp"),
                IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.reportIdentifiers());
    }

    @Test
    void metricOfYunfanCarriesValueAndEmptyUnit() {
        IotDevicePropertyDO p = new IotDevicePropertyDO();
        p.setValue(47);
        p.setUpdateTime(LocalDateTime.of(2026, 11, 24, 10, 56, 39).plusNanos(500_000_000));
        var metric = IotGuardDeviceApiImpl.metricOf("movementSigns", p, true);
        assertEquals(47, metric.value());
        assertEquals("", metric.unit());
        assertEquals(LocalDateTime.of(2026, 11, 24, 10, 56, 39)
                .atZone(ZoneOffset.of("+8")).toInstant().toEpochMilli() + 500, (long) metric.observedAt());
    }

    @Test
    void metricOfDefaultKeepsLegacyUnits() {
        IotDevicePropertyDO p = new IotDevicePropertyDO();
        p.setValue(72);
        assertEquals("bpm", IotGuardDeviceApiImpl.metricOf("heartRate", p, false).unit());
        assertEquals("次/分", IotGuardDeviceApiImpl.metricOf("breathRate", p, false).unit());
        assertEquals("%", IotGuardDeviceApiImpl.metricOf("progress", p, false).unit());
        assertEquals("", IotGuardDeviceApiImpl.metricOf("inBed", p, false).unit());
    }

    // ---------- 2026-12-02 维森 additive 分支 ----------

    @Test
    void weisensingAllowsVitalKeysOnly() {
        for (String key : Set.of("heartRate", "breathRate", "bodyMontion", "isBed", "liquid", "temperature")) {
            assertTrue(IotGuardDeviceApiImpl.metricAllowed(key, false, true), key);
        }
        // 告警脉冲/序号不入 metrics；中物云/云帆键不交叉（IOT-18）
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("call", false, true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("sos", false, true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("number", false, true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("progress", false, true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("inBed", false, true));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("movementSigns", false, true));
        // 维森键不进中物云白名单（两参重载行为不变）
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("isBed", false));
        assertFalse(IotGuardDeviceApiImpl.metricAllowed("temperature", false));
    }

    @Test
    void metricOfWeisensingTemperatureUnitAndLegacyHeartUnits() {
        IotDevicePropertyDO p = new IotDevicePropertyDO();
        p.setValue(36.57);
        assertEquals("°C", IotGuardDeviceApiImpl.metricOf("temperature", p, false, true).unit());
        assertEquals("bpm", IotGuardDeviceApiImpl.metricOf("heartRate", p, false, true).unit());
        assertEquals("次/分", IotGuardDeviceApiImpl.metricOf("breathRate", p, false, true).unit());
        assertEquals("", IotGuardDeviceApiImpl.metricOf("isBed", p, false, true).unit());
        assertEquals("", IotGuardDeviceApiImpl.metricOf("liquid", p, false, true).unit());
        // 非维森路径体温无单位（中物云键集本就不含 temperature，单位映射不受影响）
        assertEquals("", IotGuardDeviceApiImpl.metricOf("temperature", p, false).unit());
    }
}
