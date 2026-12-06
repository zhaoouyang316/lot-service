package cn.iocoder.yudao.module.guard.framework.zhongwuyun.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** 不生成 toString，避免凭证随配置日志泄露。配置对象不对外返回。 */
@Getter
@Setter
@Validated
@ConfigurationProperties("guard.zhongwuyun")
public class ZhongwuyunProperties {
    private boolean connectivityEnabled;
    @Valid
    private Http http = new Http();
    @Valid
    private Mqtt mqtt = new Mqtt();

    @Getter @Setter
    public static class Http {
        private String baseUrl = "https://healthtest.woosleep.cn";
        /** 仅经明确确认的 HTTP 测试环境开启，默认仍要求 HTTPS。 */
        private boolean allowInsecureHttp;
        private String appKey = "";
        private String appSecret = "";
        @Min(1) @Max(15)
        private int timeoutSeconds = 5;
    }

    @Getter @Setter
    public static class Mqtt {
        private boolean enabled;
        private String brokerUri = "tcp://120.26.22.159:1883";
        private String username = "";
        private String password = "";
        @Min(1) @Max(15)
        private int timeoutSeconds = 5;
    }
}
