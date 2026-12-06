package cn.iocoder.yudao.module.iot.framework.jsy.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 及时优（JSY）接入配置（设计稿 §8）。enabled 默认 false：回调端点/处理链装配条件，双模式一致；
 * 凭据（appSecret/callbackSecret）走连接表加密存储，主密钥沿用 yudao.iot.third-party.encryption-key，不在此配置。
 */
@ConfigurationProperties(prefix = "yudao.iot.jsy")
@Component
@Data
public class JsyProperties {

    /** 总开关：false 时回调端点与处理链不装配（默认关闭，IOT-07）。 */
    private boolean enabled = false;

    /** 原始健康 JSON 日志开关（默认关闭，IOT-16；开启时输出的是脱敏后 JSON，明文手机号不落日志）。 */
    private boolean rawLogEnabled = false;

    private Callback callback = new Callback();

    /** P2 订阅同步与对账配置（设计稿 §6.4）。 */
    private Subscription subscription = new Subscription();

    /** P2 增量拉取补偿配置（设计稿 §6.6）。 */
    private Compensation compensation = new Compensation();

    @Data
    public static class Callback {
        /** 回调有界内存队列容量；队列满回 503 让对方重推（崩溃丢队列由 P2 增量拉取补偿兜底）。 */
        private int queueCapacity = 1000;
        /** 异步处理线程数。 */
        private int workers = 2;
        /** eventId 幂等窗口（小时）；对方重试最长跨度≈8.6h，48h 覆盖。 */
        private int eventTtlHours = 48;
        /** 时间戳偏差容忍（分钟），与对方调用侧 ±5 分钟对齐。 */
        private int timestampSkewMinutes = 5;
        /** recordId 业务幂等窗口（天），防「回调 + 增量拉取」双通道重复入库。 */
        private int recordTtlDays = 7;
        /**
         * 公网回调入口基址（Q14，如 https://example.invalid/admin-api）；
         * 空 = 暂不创建订阅（等 APISIX 路由就绪），对账任务会持续提醒。
         */
        private String publicBaseUrl;
    }

    @Data
    public static class Subscription {
        /** 订阅同步与对账总开关（false 时仅人工调用，不自动同步）。 */
        private boolean enabled = true;
        /** 对账周期（秒），默认 1h（设计稿 §6.4）。 */
        private int reconcileIntervalSeconds = 3600;
    }

    @Data
    public static class Compensation {
        /** 增量拉取补偿开关（设计稿 §6.6）。 */
        private boolean enabled = true;
        /** 补偿周期（秒），默认 5min。 */
        private int intervalSeconds = 300;
        /** 首次回拉天数（Q9 定案：近 7 天；游标不存在时以此初始化）。 */
        private int backfillDays = 7;
        /** 单设备单事件单轮最大拉取页数（防死循环保护）。 */
        private int maxPagesPerRound = 50;
    }
}