package cn.iocoder.yudao.iotguard;

import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.permission.PermissionCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.tenant.TenantCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.logger.OperateLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.dict.DictDataCommonApi;
import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiAccessLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.infra.logger.ApiErrorLogCommonApi;
import cn.iocoder.yudao.framework.security.core.rpc.LoginUserRequestInterceptor;
import cn.iocoder.yudao.framework.tenant.core.rpc.TenantRequestInterceptor;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.sms.SmsSendApi;
import cn.iocoder.yudao.module.system.api.mail.MailSendApi;
import cn.iocoder.yudao.module.system.api.notify.NotifyMessageSendApi;
import org.springframework.cloud.openfeign.*;
import org.springframework.context.annotation.*;

/** [IOT-DEPLOY] One remote proxy per public contract, unique contextIds, no server imports.
 * Explicit URLs work without discovery. Empty URL uses the independently configured registry.
 * No @Primary/bean override and no duplicate Guard-standalone RPC registration.
 */
@Configuration(proxyBeanMethods=false)
@EnableFeignClients(clients={IotGuardRpcConfiguration.Token.class,IotGuardRpcConfiguration.Permission.class,
        IotGuardRpcConfiguration.Tenant.class,IotGuardRpcConfiguration.OperationLog.class,IotGuardRpcConfiguration.Dict.class,
        IotGuardRpcConfiguration.AccessLog.class,IotGuardRpcConfiguration.ErrorLog.class,IotGuardRpcConfiguration.User.class,
        IotGuardRpcConfiguration.Sms.class,IotGuardRpcConfiguration.Mail.class,IotGuardRpcConfiguration.Notify.class})
public class IotGuardRpcConfiguration {
    @FeignClient(name="system-server",contextId="iotGuardToken",url="${iot-guard.rpc.system-url:}") public interface Token extends OAuth2TokenCommonApi { }
    @FeignClient(name="system-server",contextId="iotGuardPermission",url="${iot-guard.rpc.system-url:}") public interface Permission extends PermissionCommonApi { }
    @FeignClient(name="system-server",contextId="iotGuardTenant",url="${iot-guard.rpc.system-url:}") public interface Tenant extends TenantCommonApi { }
    @FeignClient(name="system-server",contextId="iotGuardOperationLog",url="${iot-guard.rpc.system-url:}") public interface OperationLog extends OperateLogCommonApi { }
    @FeignClient(name="system-server",contextId="iotGuardDict",url="${iot-guard.rpc.system-url:}") public interface Dict extends DictDataCommonApi { }
    @FeignClient(name="infra-server",contextId="iotGuardAccessLog",url="${iot-guard.rpc.infra-url:}") public interface AccessLog extends ApiAccessLogCommonApi { }
    @FeignClient(name="infra-server",contextId="iotGuardErrorLog",url="${iot-guard.rpc.infra-url:}") public interface ErrorLog extends ApiErrorLogCommonApi { }
    @FeignClient(name="system-server",contextId="iotGuardUser",url="${iot-guard.rpc.system-url:}") public interface User extends AdminUserApi { }
    @FeignClient(name="system-server",contextId="iotGuardSms",url="${iot-guard.rpc.system-url:}") public interface Sms extends SmsSendApi { }
    @FeignClient(name="system-server",contextId="iotGuardMail",url="${iot-guard.rpc.system-url:}") public interface Mail extends MailSendApi { }
    @FeignClient(name="system-server",contextId="iotGuardNotify",url="${iot-guard.rpc.system-url:}") public interface Notify extends NotifyMessageSendApi { }
    @Bean public LoginUserRequestInterceptor iotGuardLoginUserRequestInterceptor(){return new LoginUserRequestInterceptor();}
    @Bean public TenantRequestInterceptor iotGuardTenantRequestInterceptor(){return new TenantRequestInterceptor();}
}
