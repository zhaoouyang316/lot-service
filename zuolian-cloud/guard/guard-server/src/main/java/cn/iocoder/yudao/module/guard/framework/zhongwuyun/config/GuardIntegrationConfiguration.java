package cn.iocoder.yudao.module.guard.framework.zhongwuyun.config;

import cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt.GuardMqttClientFactory;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.context.annotation.PropertySources;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

@Configuration(value = "guardIntegrationConfiguration", proxyBeanMethods = false)
@EnableConfigurationProperties(ZhongwuyunProperties.class)
@PropertySources({
    @PropertySource("classpath:guard-defaults.properties"),
    @PropertySource(value = "file:${guard.local-config:.guard-local.properties}", ignoreResourceNotFound = true)
})
public class GuardIntegrationConfiguration {
    @Bean("guardHttpClient")
    public HttpClient guardHttpClient(ZhongwuyunProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(properties.getHttp().getTimeoutSeconds()))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Bean("guardClock")
    public Clock guardClock() { return Clock.systemUTC(); }

    @Bean("guardMqttClientFactory")
    public GuardMqttClientFactory guardMqttClientFactory() {
        // 仅调用诊断接口时才创建客户端；启动时不连接，不订阅、不发布。
        return (uri, clientId) -> new MqttClient(uri, clientId, new MemoryPersistence());
    }
}
