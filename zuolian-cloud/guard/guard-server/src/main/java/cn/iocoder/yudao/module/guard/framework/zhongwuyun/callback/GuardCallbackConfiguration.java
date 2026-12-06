package cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback;

import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import javax.sql.DataSource;
import cn.iocoder.yudao.framework.common.util.integration.JdbcIntegrationExchangeLog;
import cn.iocoder.yudao.framework.common.util.integration.IntegrationExchangeFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import java.util.Map;

@Configuration(value="guardCallbackConfiguration", proxyBeanMethods=false)
@EnableConfigurationProperties(GuardCallbackProperties.class)
@ConditionalOnProperty(prefix="guard.zhongwuyun.callback", name="enabled", havingValue="true")
public class GuardCallbackConfiguration {
    /** [IOT-DEPLOY] Guard owns its journal and datasource; IoT never writes this table. */
    @Bean("guardIntegrationExchangeLog")
    public JdbcIntegrationExchangeLog exchangeLog(GuardCallbackProperties properties, ObjectProvider<DataSource> sources) {
        return new JdbcIntegrationExchangeLog(callbackSource(properties,sources),"guard_integration_exchange_log");
    }
    @Bean("guardCallbackExchangeFilter")
    public FilterRegistrationBean<IntegrationExchangeFilter> exchangeFilter(
            @Qualifier("guardIntegrationExchangeLog") JdbcIntegrationExchangeLog log) {
        var bean=new FilterRegistrationBean<>(new IntegrationExchangeFilter(log,Map.of(
                "/v2-pass/guard/report/notice","REPORT_NOTICE",
                "/v2-pass/guard/report/result","REPORT_RESULT"),
                Map.of("/v2-pass/guard/report/result",1L)));
        bean.setName("guardCallbackExchangeFilter");
        bean.setOrder(-108); return bean;
    }
    @Bean("guardCallbackFilter")
    public FilterRegistrationBean<GuardCallbackFilter> callbackFilter() {
        var registration = new FilterRegistrationBean<>(new GuardCallbackFilter());
        registration.setOrder(-107);
        return registration;
    }
    @Bean("guardCallbackInbox")
    public GuardCallbackInbox callbackInbox(GuardCallbackProperties properties, ObjectProvider<DataSource> sources) {
        return new GuardCallbackInbox(callbackSource(properties,sources));
    }
    public DataSource callbackSource(GuardCallbackProperties properties, ObjectProvider<DataSource> sources) {
        DataSource source;
        if (!properties.getJdbcUrl().isBlank()) {
            // 独立部署可配置自己的库；聚合部署通常复用应用DataSource。均只写guard自有表。
            var dedicated = new DriverManagerDataSource();
            dedicated.setUrl(properties.getJdbcUrl()); dedicated.setUsername(properties.getJdbcUsername());
            dedicated.setPassword(properties.getJdbcPassword()); source = dedicated;
        } else {
            source = sources.getIfAvailable();
            if (source == null) { throw new IllegalStateException("回调需要DataSource或独立callback.jdbc-url，并先导入收件箱SQL"); }
        }
        return source;
    }
}
