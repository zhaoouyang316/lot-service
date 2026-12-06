package cn.iocoder.yudao.guard;

import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiAccessLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiErrorLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.permission.PermissionCommonApi;
import cn.iocoder.yudao.framework.security.core.rpc.LoginUserRequestInterceptor;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 独立入口专属：为同服务的不同契约使用唯一 contextId，不开启全局 Bean 覆盖。 */
@Configuration(value = "guardStandaloneRpcConfiguration", proxyBeanMethods = false)
@EnableFeignClients(clients = {
        GuardStandaloneRpcConfiguration.TokenClient.class,
        GuardStandaloneRpcConfiguration.PermissionClient.class,
        GuardStandaloneRpcConfiguration.AccessLogClient.class,
        GuardStandaloneRpcConfiguration.ErrorLogClient.class,
        GuardStandaloneRpcConfiguration.IotDeviceClient.class})
public class GuardStandaloneRpcConfiguration {
    @FeignClient(name = "system-server", contextId = "guardTokenClient")
    public interface TokenClient extends OAuth2TokenCommonApi { }

    @FeignClient(name = "system-server", contextId = "guardPermissionClient")
    public interface PermissionClient extends PermissionCommonApi { }

    @FeignClient(name = "infra-server", contextId = "guardAccessLogClient")
    public interface AccessLogClient extends ApiAccessLogCommonApi { }

    @FeignClient(name = "infra-server", contextId = "guardErrorLogClient")
    public interface ErrorLogClient extends ApiErrorLogCommonApi { }

    @FeignClient(name="iot-server",contextId="guardIotDeviceClient",url="${guard.device.iot-url:}",configuration=IotClientOptions.class)
    public interface IotDeviceClient extends cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceApi { }
    public static class IotClientOptions {
        @Bean public feign.Retryer guardIotNoRetry() { return feign.Retryer.NEVER_RETRY; }
        @Bean public feign.Request.Options guardIotTimeouts() {
            return new feign.Request.Options(5, java.util.concurrent.TimeUnit.SECONDS,20,java.util.concurrent.TimeUnit.SECONDS,false);
        }
    }

    @Bean("guardLoginUserRequestInterceptor")
    public LoginUserRequestInterceptor guardLoginUserRequestInterceptor() {
        return new LoginUserRequestInterceptor();
    }
}
