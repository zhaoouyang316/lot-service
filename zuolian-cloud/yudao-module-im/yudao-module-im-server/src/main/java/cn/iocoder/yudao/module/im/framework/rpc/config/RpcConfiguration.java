package cn.iocoder.yudao.module.im.framework.rpc.config;

import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import cn.iocoder.yudao.module.member.api.user.MemberUserApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(prefix="yudao.im.rpc", name="enabled", havingValue="true", matchIfMissing=true)
@Configuration(value = "imRpcConfiguration", proxyBeanMethods = false)
@EnableFeignClients(clients = {AdminUserApi.class, WebSocketSenderApi.class,
        MemberUserApi.class, OAuth2TokenCommonApi.class})
public class RpcConfiguration {
}
