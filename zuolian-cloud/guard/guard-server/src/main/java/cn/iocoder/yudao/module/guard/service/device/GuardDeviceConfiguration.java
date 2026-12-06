package cn.iocoder.yudao.module.guard.service.device;

import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackConfiguration;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback.GuardCallbackProperties;
import cn.iocoder.yudao.module.guard.service.alert.GuardFallAlertRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import javax.sql.DataSource;

/** [IOT-DEPLOY] Explicit opt-in after migration; same Guard DB as callback inbox.
 * No automatic DDL; deployment topology requires separate acceptance.
 */
@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(prefix="guard.device",name="enabled",havingValue="true")
public class GuardDeviceConfiguration {
    @Bean public GuardDeviceRepository guardDeviceRepository(GuardCallbackProperties props,
            ObjectProvider<DataSource> sources,GuardCallbackConfiguration callback) {
        return new GuardDeviceRepository(callback.callbackSource(props,sources));
    }
    /** [IOT-DEPLOY] Fall alert persistence shares the same Guard DB as the device repository. */
    @Bean public GuardFallAlertRepository guardFallAlertRepository(GuardCallbackProperties props,
            ObjectProvider<DataSource> sources,GuardCallbackConfiguration callback) {
        return new GuardFallAlertRepository(callback.callbackSource(props,sources));
    }
}
