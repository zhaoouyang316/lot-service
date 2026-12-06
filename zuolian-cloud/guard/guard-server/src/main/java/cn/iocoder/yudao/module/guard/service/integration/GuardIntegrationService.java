package cn.iocoder.yudao.module.guard.service.integration;

import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.ProbeResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.http.ZhongwuyunHttpConnectivityProbe;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.ZhongwuyunMqttConnectivityProbe;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.Clock;

@Service
public class GuardIntegrationService {
    private final ZhongwuyunProperties properties;
    private final ZhongwuyunHttpConnectivityProbe http;
    private final ZhongwuyunMqttConnectivityProbe mqtt;
    private final Clock clock;

    public GuardIntegrationService(ZhongwuyunProperties properties, ZhongwuyunHttpConnectivityProbe http,
            ZhongwuyunMqttConnectivityProbe mqtt, @Qualifier("guardClock") Clock clock) {
        this.properties = properties;
        this.http = http;
        this.mqtt = mqtt;
        this.clock = clock;
    }

    // Service 层授权使本地 API 与远程 HTTP 调用都经过相同权限边界。
    @PreAuthorize("@guardAccessPolicy.isAdmin() and @ss.hasPermission('guard:integration:check')")
    public GuardConnectivityRespDTO checkConnectivity() {
        if (!properties.isConnectivityEnabled()) {
            ProbeResult disabled = new ProbeResult(State.DISABLED, null, "连通性诊断未启用");
            return new GuardConnectivityRespDTO(clock.instant(), disabled, disabled, "UNVERIFIED");
        }
        return new GuardConnectivityRespDTO(clock.instant(), http.check(), mqtt.check(), "UNVERIFIED");
    }
}
