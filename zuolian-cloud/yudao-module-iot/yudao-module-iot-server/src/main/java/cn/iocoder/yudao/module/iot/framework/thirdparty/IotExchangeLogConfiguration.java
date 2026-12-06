package cn.iocoder.yudao.module.iot.framework.thirdparty;

import cn.iocoder.yudao.framework.common.util.integration.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.beans.factory.annotation.Qualifier;
import javax.sql.DataSource;
import java.util.Map;

/** [IOT-DEPLOY] IoT-owned JDBC journal in either deployment mode, without Guard dependency.
 * No schema auto-creation; apply the module migration before IDEA restart.
 */
@Configuration(proxyBeanMethods=false)
public class IotExchangeLogConfiguration {
    @Bean("iotIntegrationExchangeLog")
    public JdbcIntegrationExchangeLog exchangeLog(DataSource source) {
        return new JdbcIntegrationExchangeLog(source,"iot_integration_exchange_log");
    }
    @Bean("iotMonitoringExchangeFilter")
    public FilterRegistrationBean<IntegrationExchangeFilter> exchangeFilter(
            @Qualifier("iotIntegrationExchangeLog") JdbcIntegrationExchangeLog log) {
        var bean=new FilterRegistrationBean<>(new IntegrationExchangeFilter(log,Map.of(
                "/admin-api/iot/third-party-monitoring/start","MONITOR_START_CLICK",
                "/admin-api/iot/third-party-monitoring/stop","MONITOR_STOP_CLICK")));
        bean.setName("iotMonitoringExchangeFilter");
        bean.setOrder(-108);return bean;
    }
}
