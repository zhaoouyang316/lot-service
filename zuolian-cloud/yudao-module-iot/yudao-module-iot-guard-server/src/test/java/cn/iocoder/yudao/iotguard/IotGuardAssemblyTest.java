package cn.iocoder.yudao.iotguard;

import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.permission.PermissionCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.tenant.TenantCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.logger.OperateLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.dict.DictDataCommonApi;
import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiAccessLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiErrorLogCommonApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.sms.SmsSendApi;
import cn.iocoder.yudao.module.system.api.mail.MailSendApi;
import cn.iocoder.yudao.module.system.api.notify.NotifyMessageSendApi;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackConfiguration;
import cn.iocoder.yudao.module.iot.framework.thirdparty.IotExchangeLogConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.io.ClassPathResource;
import javax.sql.DataSource;
import static org.assertj.core.api.Assertions.*;

/** Narrow assembly: real Feign proxies + both module journal beans, no devices/ports/DB IO.
 * Does not claim a full IoT deployment or external service availability.
 */
class IotGuardAssemblyTest {
    @Test void remoteContractsAndBothModuleFiltersCoexistWithoutBeanOverrides() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(FeignAutoConfiguration.class))
                .withUserConfiguration(IotGuardRpcConfiguration.class,GuardCallbackConfiguration.class,IotExchangeLogConfiguration.class)
                .withBean(DataSource.class,()->new DriverManagerDataSource("jdbc:h2:mem:combo;MODE=MySQL","sa",""))
                .withPropertyValues("spring.main.allow-bean-definition-overriding=false","guard.zhongwuyun.callback.enabled=true",
                        "iot-guard.rpc.system-url=http://127.0.0.1:1","iot-guard.rpc.infra-url=http://127.0.0.1:1")
                .run(context->{
                    assertThat(context).hasNotFailed();
                    for(Class<?> type:new Class<?>[]{OAuth2TokenCommonApi.class,PermissionCommonApi.class,TenantCommonApi.class,
                            OperateLogCommonApi.class,DictDataCommonApi.class,ApiAccessLogCommonApi.class,ApiErrorLogCommonApi.class,
                            AdminUserApi.class,SmsSendApi.class,MailSendApi.class,NotifyMessageSendApi.class}) {
                        assertThat(context.getBeansOfType(type)).hasSize(1);
                    }
                    assertThat(context).hasBean("guardIntegrationExchangeLog").hasBean("iotIntegrationExchangeLog");
                    var guard=context.getBean("guardCallbackExchangeFilter",FilterRegistrationBean.class);
                    var iot=context.getBean("iotMonitoringExchangeFilter",FilterRegistrationBean.class);
                    assertThat(guard.getFilter()).isNotSameAs(iot.getFilter());
                    assertThat(guard.getOrder()).isEqualTo(-108);assertThat(iot.getOrder()).isEqualTo(-108);
                });
    }
    @Test void hostHasExplicitScanBoundaryAndDedicatedConfiguration()throws Exception {
        var scan=IotGuardServerApplication.class.getAnnotation(ComponentScan.class);
        assertThat(scan.basePackages()).containsExactly("cn.iocoder.yudao.module.iot","cn.iocoder.yudao.module.guard");
        assertThat(scan.excludeFilters()[0].classes()).extracting(Class::getName).contains(
                "cn.iocoder.yudao.module.iot.IoTServerApplication","cn.iocoder.yudao.module.iot.framework.rpc.config.RpcConfiguration");
        String yaml=new String(new ClassPathResource("iot-guard.yaml").getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        assertThat(yaml).contains("IOT_GUARD_CONFIG","48092","allow-bean-definition-overriding: false","allow-circular-references: false");
        assertThat(yaml).doesNotContain("optional:classpath:application-","optional:nacos:");
        assertThat(IotGuardServerApplication.class.getPackageName()).doesNotStartWith("cn.iocoder.yudao.module.");
    }
}
