package cn.iocoder.yudao.module.iot.core.enums;

import cn.hutool.core.util.ArrayUtil;
import cn.iocoder.yudao.framework.common.core.ArrayValuable;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;

/**
 * IoT 协议类型枚举
 *
 * 用于定义传输层协议类型
 *
 * @author 芋道源码
 */
@RequiredArgsConstructor
@Getter
public enum IotProtocolTypeEnum implements ArrayValuable<String> {

    TCP("tcp"),
    UDP("udp"),
    WEBSOCKET("websocket"),
    HTTP("http"),
    MQTT("mqtt"),
    EMQX("emqx"),
    COAP("coap"),
    MODBUS_TCP_CLIENT("modbus_tcp_client"),
    MODBUS_TCP_SERVER("modbus_tcp_server"),
    /**
     * [IOT-DEPLOY] 2026-11-13 维森感知厂商私有 TCP 协议（48092 独立服务，不走 iot-gateway 连接体系）。
     * 产品标记 protocol_type=weisensing 后，设备列表以此识别厂商专属维护页入口；
     * 后续新增厂商私有协议时同模式加枚举（协议即路由，IOT-18）。
     */
    WEISENSING("weisensing"),
    /**
     * [IOT-DEPLOY] 2026-11-23 云帆瑞达 FDV6-W 厂商私有 MQTT 协议（/Radar60FL topic，YunfanCollector 采集，
     * 不走 iot-gateway /sys/# 订阅）。产品标记 protocol_type=yunfan 后走云帆识别/命令/维护页链路（IOT-18）。
     * 补齐阶段1-6 遗漏：SQL 只加了 iot_protocol_type 字典，未加本枚举，导致产品无法选/改协议类型为 yunfan。
     */
    YUNFAN("yunfan");

    public static final String[] ARRAYS = Arrays.stream(values()).map(IotProtocolTypeEnum::getType).toArray(String[]::new);

    /**
     * 类型
     */
    private final String type;

    @Override
    public String[] array() {
        return ARRAYS;
    }

    public static IotProtocolTypeEnum of(String type) {
        return ArrayUtil.firstMatch(e -> e.getType().equals(type), values());
    }

}
