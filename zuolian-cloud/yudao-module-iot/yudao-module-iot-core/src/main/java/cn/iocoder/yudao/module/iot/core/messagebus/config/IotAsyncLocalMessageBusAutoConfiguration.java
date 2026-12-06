package cn.iocoder.yudao.module.iot.core.messagebus.config;

import cn.iocoder.yudao.module.iot.core.messagebus.core.asynclocal.IotAsyncLocalMessageBus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * IoT 异步本地消息总线自动配置
 *
 * 与 {@link IotMessageBusAutoConfiguration} 中各实现（local、redis、kafka、rocketmq、rabbitmq）的
 * ConditionalOnProperty 互斥：仅当 yudao.iot.message-bus.type=async-local 时装配，
 * 不修改既有自动配置与默认值（local 的 matchIfMissing 语义保持不变）。
 *
 * @author 芋道源码
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "yudao.iot.message-bus", name = "type", havingValue = "async-local")
@Slf4j
public class IotAsyncLocalMessageBusAutoConfiguration {

    @Bean
    public IotAsyncLocalMessageBus iotAsyncLocalMessageBus() {
        log.info("[iotAsyncLocalMessageBus][创建 IoT 异步本地消息总线]");
        return new IotAsyncLocalMessageBus();
    }

}
