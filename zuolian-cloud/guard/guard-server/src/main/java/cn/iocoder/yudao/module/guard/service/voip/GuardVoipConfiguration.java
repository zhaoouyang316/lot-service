package cn.iocoder.yudao.module.guard.service.voip;

import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackConfiguration;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.net.http.HttpClient;

/**
 * VOIP 装配：Repository 复用 callback inbox 同一 Guard 数据源；WeChatClient 复用 guardHttpClient。
 *
 * <p>[IOT-DEPLOY] owner=guard-server; modes=integrated,standalone（同一业务实现，无复制代码）。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "guard.device", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(GuardVoipProperties.class)
public class GuardVoipConfiguration {
    /** 与设备仓储/跌倒告警同一 Guard 库（callbackSource 选源逻辑见 GuardCallbackConfiguration）。 */
    @Bean public GuardVoipRepository guardVoipRepository(GuardCallbackProperties props,
            ObjectProvider<DataSource> sources, GuardCallbackConfiguration callback) {
        return new GuardVoipRepository(callback.callbackSource(props, sources));
    }
    /** wecooper / 小程序服务端两个外部 HTTP，共用 guardHttpClient（NEVER 重定向）。 */
    @Bean public GuardVoipWeChatClient guardVoipWeChatClient(@Qualifier("guardHttpClient") HttpClient http,
            GuardVoipProperties voipProps) {
        return new GuardVoipWeChatClient(http, voipProps);
    }
}
