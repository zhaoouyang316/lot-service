package cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "guard.zhongwuyun.callback")
public class GuardCallbackProperties {
    private boolean enabled;
    // 不生成 toString，避免打印数据库密码。回调遵循供应商文档，不要求独立令牌。
    private String jdbcUrl = "";
    private String jdbcUsername = "";
    private String jdbcPassword = "";
}
