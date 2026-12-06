package cn.iocoder.yudao.module.iot.service.ota.android;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * IoT OTA 配置项（Android 中控 OTA 专用）
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 配置前缀 yudao.iot.ota；enabled=false 时不启动 MQTT 桥与定时比对，只有下载 Controller 可用。
 * 测试环境配置示例见 application-local.yaml 与 ANDROID_OTA.md。
 *
 * @author 芋道源码
 */
@Component
@ConfigurationProperties("yudao.iot.ota")
@Data
public class IotOtaProperties {

    /**
     * 是否启用 Android OTA 桥（MQTT 出站客户端 + 定时版本比对）
     *
     * 默认关闭，避免未配置 broker 时启动报错；启用需完整配置 mqtt.broker-uri
     */
    private boolean enabled = false;

    /**
     * MQTT 出站客户端配置
     */
    private Mqtt mqtt = new Mqtt();

    /**
     * Android 中控设备约定
     */
    private Android android = new Android();

    /**
     * 下载端点配置
     */
    private Download download = new Download();

    /**
     * 定时版本比对配置
     */
    private Check check = new Check();

    public static class Mqtt {

        /**
         * EMQX Broker 地址，例如 tcp://192.168.11.243:1883
         */
        private String brokerUri;
        /**
         * MQTT 用户名（匿名 Broker 可留空）
         */
        private String username;
        /**
         * MQTT 密码（匿名 Broker 可留空）
         */
        private String password;
        /**
         * Topic 前缀，下行/上行 topic = {prefix}/android/ota/{deviceKey}/upgrade|progress
         *
         * 默认空串，即 android/ota/...；Android 端公网入口为 ws://example.invalid/guard-mqtt/android/ota
         */
        private String topicPrefix = "";

        public String getBrokerUri() {
            return brokerUri;
        }

        public String getUsername() {
            return username;
        }

        public String getPassword() {
            return password;
        }

        public String getTopicPrefix() {
            return topicPrefix;
        }

        public void setBrokerUri(String brokerUri) {
            this.brokerUri = brokerUri;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public void setTopicPrefix(String topicPrefix) {
            this.topicPrefix = topicPrefix;
        }
    }

    public static class Android {

        /**
         * Android 中控产品的 productKey
         *
         * MQTT 上行按 deviceKey = iot_device.deviceName 定位设备，deviceName 仅产品内唯一，
         * 因此需要该配置把 deviceName 收敛到唯一产品
         */
        private String productKey = "";

        /**
         * 桥在消息总线的 serverId 标识
         *
         * 设备经桥上行后 serverId 记录为该值，下行消息按它路由到桥（参考 iot-gateway 协议接入的 serverId 机制）
         */
        private String serverId = "android-ota";

        public String getProductKey() {
            return productKey;
        }

        public String getServerId() {
            return serverId;
        }

        public void setProductKey(String productKey) {
            this.productKey = productKey;
        }

        public void setServerId(String serverId) {
            this.serverId = serverId;
        }
    }

    /**
     * 下载模式
     */
    public enum DownloadMode {

        /**
         * 服务端流式转发文件（支持 Range 断点续传，token 不暴露给客户端之外的地址）
         */
        PROXY,
        /**
         * 302 重定向到固件 fileUrl（要求文件服务公网可达，效率更高但脱离 token 保护）
         */
        REDIRECT

    }

    public static class Download {

        /**
         * 下载模式，默认 proxy 流式转发
         */
        private DownloadMode mode = DownloadMode.PROXY;
        /**
         * 对外可达的基础地址（不含路径），例如 https://example.invalid
         *
         * 下行指令中 fileUrl = {publicBaseUrl}/v2-pass/iot/ota/download?token={token}；
         * 为空时回退固件表原始 fileUrl（内网/文件服务可达场景）
         */
        private String publicBaseUrl = "";
        /**
         * downloadToken 有效期（小时），默认 24 小时，校验通过后自动续期
         */
        private Integer tokenTtlHours = 24;

        public DownloadMode getMode() {
            return mode;
        }

        public String getPublicBaseUrl() {
            return publicBaseUrl;
        }

        public Integer getTokenTtlHours() {
            return tokenTtlHours;
        }

        public void setMode(DownloadMode mode) {
            this.mode = mode;
        }

        public void setPublicBaseUrl(String publicBaseUrl) {
            this.publicBaseUrl = publicBaseUrl;
        }

        public void setTokenTtlHours(Integer tokenTtlHours) {
            this.tokenTtlHours = tokenTtlHours;
        }
    }

    public static class Check {

        /**
         * 是否启用定时版本比对调度器
         */
        private boolean enabled = true;
        /**
         * 扫描间隔（秒），默认 24 小时（86400 秒）
         */
        private Integer intervalSeconds = 86400;

        public boolean isEnabled() {
            return enabled;
        }

        public Integer getIntervalSeconds() {
            return intervalSeconds;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public void setIntervalSeconds(Integer intervalSeconds) {
            this.intervalSeconds = intervalSeconds;
        }
    }

}
