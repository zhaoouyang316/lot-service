package cn.iocoder.yudao.guard;

import cn.iocoder.yudao.framework.security.config.YudaoSecurityRpcAutoConfiguration;
import cn.iocoder.yudao.framework.apilog.config.YudaoApiLogRpcAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Map;

/** 独立入口放在 module 扫描范围外，避免污染聚合启动。 */
@SpringBootApplication(scanBasePackages = "cn.iocoder.yudao.module.guard",
        exclude = {YudaoSecurityRpcAutoConfiguration.class, YudaoApiLogRpcAutoConfiguration.class})
@Import(GuardStandaloneRpcConfiguration.class)
public class GuardServerApplication {
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(GuardServerApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", "guard"));
        application.run(args);
    }
}
