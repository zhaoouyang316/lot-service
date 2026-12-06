package cn.iocoder.yudao.module.guard.service.voip;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 微信硬件 VOIP（设备直连安卓 WMPF）配置。
 *
 * <p>[IOT-DEPLOY]
 * owner: guard-server
 * modes: integrated, standalone
 * dependencies: guard 自有表 + wecooper / 微信小程序服务端两个外部 HTTP；媒体流不经本服务
 * config: guard.voip.*（默认 enabled=false，验证环境显式开启；两模式各自配置文件同步）
 * state: 全部在 MySQL（guard_voip_* 三表），无进程内持久状态
 * idempotency: 注册/授权/通话事件均按唯一键或状态机幂等
 * failure: 外部 HTTP 失败显式抛错（503/502），不静默伪造注册成功
 * verification: 表结构/接口/状态机单测待补；wecooper 报文核对属平台前置项 P2/P3
 */
@ConfigurationProperties(prefix = "guard.voip")
public class GuardVoipProperties {

    /** 总开关（默认关；灰度用，false 时预检一律拒绝）。 */
    private boolean enabled = false;

    /** 微信终端合作平台（wecooper）对接。凭据外置环境变量，不入源码（IOT-08）。 */
    private final WeCooper wecooper = new WeCooper();
    /** 小程序服务端（snTicket 用 access_token）。与 member 登录同 appid，secret 同值同步维护。 */
    private final Miniapp miniapp = new Miniapp();

    /** 未接兜底超时：呼叫中超过该时长无事件 → 未接听。 */
    private Duration noAnswerTimeout = Duration.ofSeconds(60);
    /** 兜底扫描周期。 */
    private Duration scanInterval = Duration.ofSeconds(30);

    public static class WeCooper {
        /** addDevice 服务地址（wecooper 文档核对后配置；未配置时注册返回 503）。 */
        private String baseUrl = "";
        /** 移动应用 appId（文档称 hostAppId）。 */
        private String hostAppId = "${WECOOPER_HOST_APP_ID:}";
        /** 移动应用密钥（环境变量注入，禁止入库入日志）。 */
        private String appSecret = "${WECOOPER_APP_SECRET:}";
        /** 平台分配的设备类型编号（P3 审核通过后获得）。 */
        private String modelId = "";
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String v) { this.baseUrl = v; }
        public String getHostAppId() { return hostAppId; }
        public void setHostAppId(String v) { this.hostAppId = v; }
        public String getAppSecret() { return appSecret; }
        public void setAppSecret(String v) { this.appSecret = v; }
        public String getModelId() { return modelId; }
        public void setModelId(String v) { this.modelId = v; }
    }

    public static class Miniapp {
        /** 小程序 appId（与 member 登录同一小程序）。 */
        private String appId = "${WECHAT_MINIAPP_APP_ID:}";
        /** 小程序 secret（环境变量注入；与 member 模块配置同值同步维护）。 */
        private String secret = "${WECHAT_MINIAPP_SECRET:}";
        public String getAppId() { return appId; }
        public void setAppId(String v) { this.appId = v; }
        public String getSecret() { return secret; }
        public void setSecret(String v) { this.secret = v; }
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public WeCooper getWecooper() { return wecooper; }
    public Miniapp getMiniapp() { return miniapp; }
    public Duration getNoAnswerTimeout() { return noAnswerTimeout; }
    public void setNoAnswerTimeout(Duration v) { this.noAnswerTimeout = v; }
    public Duration getScanInterval() { return scanInterval; }
    public void setScanInterval(Duration v) { this.scanInterval = v; }
}
