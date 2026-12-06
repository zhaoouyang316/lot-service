package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 云帆瑞达 FDV6-W 采集配置（方案②：deviceType=0 直连 + protocolType=yunfan，05 §3.4）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无（纯配置载体）；被 YunfanCollector / YunfanDeviceRegistry 读取
 * config: yudao.iot.yunfan.*（IoT 专属，IOT-07）；凭据外置（IOT-08：password 由环境变量/本地配置注入，
 *         不入库、不提交、接口脱敏）；enabled=false 时不启动 MQTT 采集，避免未配 broker 时启动报错（镜像 IotOtaProperties）
 * state: 无（配置只读）
 * idempotency: 无
 * failure: broker-uri 为空且 enabled=true 时采集器跳过连接并 WARN，不抛异常阻断启动
 * verification: YunfanCollectorTest（配置门禁）；真实独立部署待验收（IOT-17）
 */
@Component
@ConfigurationProperties("yudao.iot.yunfan")
@Data
public class YunfanProperties {

    /**
     * 是否启用云帆 MQTT 采集器（SmartLifecycle）。
     *
     * <p>默认关闭，避免未配置 broker 时启动报错；启用需完整配置 mqtt.broker-uri（镜像 IotOtaProperties）。
     */
    private boolean enabled = false;

    /** EMQX 上行接入配置（单共享连接 + 通配订阅，非每设备连接）. */
    private Mqtt mqtt = new Mqtt();

    /** 采集器租约/队列/离线检查参数（IOT-12/13）. */
    private Collector collector = new Collector();

    /** 下行命令编排参数（阶段4：超时/串行锁/队列 drain，IOT-12/13/14）. */
    private Command command = new Command();

    /** 动作事件日志参数（yunfan-eventlog-v1：告警类跳变落库 + 维护页展示）. */
    private EventLog eventLog = new EventLog();

    @Data
    public static class Mqtt {

        /** EMQX Broker 地址，例如 tcp://192.168.11.243:1883（凭据外置，IOT-08）. */
        private String brokerUri;

        /** MQTT 用户名（匿名 Broker 可留空）. */
        private String username;

        /**
         * MQTT 密码（匿名 Broker 可留空）。
         *
         * <p>IOT-08：由环境变量/本地配置注入，不入库、不提交、接口脱敏；迁移保留解密旧数据所需主密钥.
         */
        private String password;

        /**
         * 上行通配订阅 topic：/Radar60FL/+/sys/property/post（+ 匹配 IMEI）。
         *
         * <p>单订阅覆盖全部云帆设备；IMEI 由采集器从 topic 解析后交 Registry 识别（05 §3.1）.
         */
        private String subscribeTopic = "/Radar60FL/+/sys/property/post";

        /** 订阅 QoS（默认 1：至少一次，去重在采集侧 SHA-256）. */
        private int qos = 1;

        /** 客户端 ID 前缀（实际 clientId 追加 owner 短 UUID 防多实例撞号）. */
        private String clientIdPrefix = "iot-yunfan-";

        /** 连接超时（秒）. */
        private int connectionTimeoutSeconds = 5;

        /** 心跳间隔（秒）. */
        private int keepAliveIntervalSeconds = 20;

        /** 连接/订阅失败后重试冷却（秒，防死 broker 拖垮协调线程）. */
        private int retrySeconds = 15;

        /**
         * 下行 set topic 模板（%s=IMEI）。【待协议核对 IOT-17】FDV6-W 下行 topic 仓库内无明确约定，
         * 暂按上行 post 对称推定 /Radar60FL/{IMEI}/sys/property/set；联调须以厂商协议 V1.3 为准核对.
         */
        private String setTopicTemplate = "/Radar60FL/%s/sys/property/set";

        /** 下行 get topic 模板（%s=IMEI）。【待协议核对 IOT-17】同 set 暂按对称推定；联调核对. */
        private String getTopicTemplate = "/Radar60FL/%s/sys/property/get";
    }

    @Data
    public static class Collector {

        /** 协调 tick 间隔（秒，镜像 IotThirdPartyCollector 3s）. */
        private int tickSeconds = 3;

        /** Redis 租约有效期（秒，IOT-13 单一执行权；owner 每 tick 续租）. */
        private int leaseSeconds = 30;

        /** 租约本地有效期（秒，略短于 leaseSeconds 防边界双跑；nanoTime 守卫）. */
        private int leaseLocalSeconds = 25;

        /** 离线检查间隔（秒，IOT-13：owner 每 30s 检查一次，15min 无上行置离线）. */
        private int offlineCheckSeconds = 30;

        /** 上行有界队列容量（满载丢弃 + 计数，防设备风暴拖垮内存，IOT-16）. */
        private int queueCapacity = 500;

        /** 每 tick 从队列 drain 的最大报文数（镜像 IotThirdPartyCollector 50）. */
        private int drainBatch = 50;

        /** 命令超时扫描间隔（秒，阶段4 CommandService 接入；镜像 WeisensingCommandScheduler 5s）. */
        private int commandScanSeconds = 5;
    }

    /**
     * 下行命令编排参数（阶段4）。状态/锁/队列外置 Redis + command_log 表（IOT-12）；
     * 每设备串行锁保证同一 IMEI 仅一条在途命令；超时不盲重试（IOT-14，set 有副作用）.
     */
    @Data
    public static class Command {

        /** SENT 无响应判超时（秒）；timeoutAt = sentAt + 本值. */
        private int timeoutSeconds = 30;

        /** 串行锁 TTL 缓冲（秒）：锁 TTL = timeoutSeconds + 本值，确保锁覆盖整个 SENT 等待期. */
        private int lockBufferSeconds = 60;

        /** 每 tick 从命令队列 drain 的最大条数（防命令风暴）. */
        private int drainBatch = 50;

        /** PENDING 卡死兜底宽限（秒）：超过本值仍未发布则重新入队恢复（Redis 队列丢失/owner 曾宕机）. */
        private int pendingGraceSeconds = 10;
    }

    /**
     * 动作事件日志参数（yunfan-eventlog-v1）。
     *
     * <p>告警类属性（fallStatus/askForHelp/residentStatus）0→1 跳变写 iot_yunfan_event_log，
     * 供维护页「事件日志」页签联调验证 + 事件审计；纯新增旁路，不影响告警业务链路。
     */
    @Data
    public static class EventLog {

        /** 是否启用动作事件落库（防误报刷量可关；关停期间跳变不记录，前值状态仍刷新）. */
        private boolean enabled = true;
    }
}