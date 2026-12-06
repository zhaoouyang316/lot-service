package cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt;

import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.ProbeResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.Arrays;
import java.util.UUID;

@Component
public class ZhongwuyunMqttConnectivityProbe {
    private final ZhongwuyunProperties properties;
    private final GuardMqttClientFactory factory;

    public ZhongwuyunMqttConnectivityProbe(ZhongwuyunProperties properties,
            @Qualifier("guardMqttClientFactory") GuardMqttClientFactory factory) {
        this.properties = properties;
        this.factory = factory;
    }

    public ProbeResult check() {
        var config = properties.getMqtt();
        if (!config.isEnabled()) {
            return new ProbeResult(State.DISABLED, null, "MQTT 诊断未启用");
        }
        if (!StringUtils.hasText(config.getBrokerUri()) || !StringUtils.hasText(config.getUsername())
                || !StringUtils.hasText(config.getPassword())) {
            return new ProbeResult(State.NOT_CONFIGURED, null, "MQTT 连接信息不完整");
        }
        IMqttClient client = null;
        char[] password = config.getPassword().toCharArray();
        try {
            URI uri = URI.create(config.getBrokerUri());
            if ((!"tcp".equalsIgnoreCase(uri.getScheme()) && !"ssl".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getPort() < 1 || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null
                    || (uri.getPath() != null && !uri.getPath().isEmpty())) {
                return new ProbeResult(State.FAILED, null, "MQTT 地址格式不符合 TCP/SSL 配置要求");
            }
            // 随机短 clientId，不顶掉业务订阅客户端，不创建持久会话。
            String clientId = "guard-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            client = factory.create(config.getBrokerUri(), clientId);
            MqttConnectOptions options = new MqttConnectOptions();
            options.setUserName(config.getUsername());
            options.setPassword(password);
            options.setCleanSession(true);
            options.setAutomaticReconnect(false);
            options.setConnectionTimeout(config.getTimeoutSeconds());
            client.connect(options);
            return new ProbeResult(State.AUTHENTICATED, null,
                    "MQTT 连接及账号认证成功；未订阅或发布，Topic 权限尚未验证");
        } catch (MqttException ex) {
            return new ProbeResult(State.FAILED, ex.getReasonCode(), "MQTT 连接或账号认证失败");
        } catch (IllegalArgumentException ex) {
            return new ProbeResult(State.FAILED, null, "MQTT 配置无效");
        } finally {
            Arrays.fill(password, '\0');
            if (client != null) {
                try {
                    if (client.isConnected()) { client.disconnectForcibly(0, 1000); }
                } catch (MqttException ignored) {
                    // 诊断不重试，始终继续释放客户端资源。
                } finally {
                    try { client.close(); } catch (MqttException ignored) { }
                }
            }
        }
    }
}
