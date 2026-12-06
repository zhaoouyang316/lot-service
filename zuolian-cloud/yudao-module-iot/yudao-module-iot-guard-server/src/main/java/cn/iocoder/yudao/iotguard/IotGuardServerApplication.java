package cn.iocoder.yudao.iotguard;

import cn.iocoder.yudao.module.iot.IoTServerApplication;
import cn.iocoder.yudao.module.iot.framework.rpc.config.RpcConfiguration;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.*;
import java.util.Map;

/**
 * [IOT-DEPLOY] Deployment host only: IoT + Guard normal JARs, one process.
 * Located outside module scans so neither existing standalone nor yudao-server picks it up.
 * Config: iot-guard.yaml + explicit external file, never dependency application.yaml.
 * State/commands/leases remain owned by IoT; callbacks/reports remain owned by Guard.
 * Verification: isolated assembly/Feign contract tests + package inspection; real topology pending.
 */
@SpringBootConfiguration
@EnableAutoConfiguration(excludeName={
        "cn.iocoder.yudao.framework.security.config.YudaoSecurityRpcAutoConfiguration",
        "cn.iocoder.yudao.framework.apilog.config.YudaoApiLogRpcAutoConfiguration",
        "cn.iocoder.yudao.framework.operatelog.config.YudaoOperateLogRpcAutoConfiguration",
        "cn.iocoder.yudao.framework.tenant.config.YudaoTenantRpcAutoConfiguration",
        "cn.iocoder.yudao.framework.dict.config.YudaoDictRpcAutoConfiguration"})
@ComponentScan(basePackages={"cn.iocoder.yudao.module.iot","cn.iocoder.yudao.module.guard"},
        excludeFilters=@ComponentScan.Filter(type=FilterType.ASSIGNABLE_TYPE,
                classes={IoTServerApplication.class,RpcConfiguration.class}))
@Import(IotGuardRpcConfiguration.class)
public class IotGuardServerApplication {
    public static void main(String[] args) { application().run(args); }
    static SpringApplication application() {
        var app=new SpringApplication(IotGuardServerApplication.class);
        app.setDefaultProperties(Map.of("spring.config.name","iot-guard"));
        return app;
    }
}
