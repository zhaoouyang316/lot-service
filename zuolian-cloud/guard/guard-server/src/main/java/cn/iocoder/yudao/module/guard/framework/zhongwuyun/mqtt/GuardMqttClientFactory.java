package cn.iocoder.yudao.module.guard.framework.zhongwuyun.mqtt;

import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;

@FunctionalInterface
public interface GuardMqttClientFactory {
    IMqttClient create(String brokerUri, String clientId) throws MqttException;
}
