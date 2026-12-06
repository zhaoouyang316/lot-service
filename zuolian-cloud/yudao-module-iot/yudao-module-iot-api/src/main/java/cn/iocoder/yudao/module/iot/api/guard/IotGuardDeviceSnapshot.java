package cn.iocoder.yudao.module.iot.api.guard;

import java.util.*;
/** No credentials, database objects or supplier connection settings leave IoT.
 * templateKey: IotThirdPartyModelTemplateEnum name (10 design §5.1/K4) resolved exactly like
 * the admin "sync model" pick (product third_party_model_template first, category fallback);
 * null = not a third-party device or no template resolvable -> app renders the fallback card.
 * protocolType: product's protocol identifier (weisensing/yunfan/...; null = unknown).
 * [IOT-DEPLOY] 2026-11-17 additive field for the App bind flow — Guard uses it to route
 * weisensing devices to BLE provisioning instead of the normal subject-pick sheet; Jackson
 * ignores it for consumers built against the old contract (integrated bean / Feign JSON). */
public record IotGuardDeviceSnapshot(String deviceId, String name, Integer deviceType,
        Integer state, String productId, String gatewayId, String serialNo,
        boolean quickCheckSupported, Map<String,Metric> metrics, Map<String,String> monitoring,
        String templateKey, String protocolType) {
    public record Metric(Object value, Long observedAt, String unit) { }
}
