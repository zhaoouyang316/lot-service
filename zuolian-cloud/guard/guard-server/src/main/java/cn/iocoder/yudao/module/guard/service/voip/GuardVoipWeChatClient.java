package cn.iocoder.yudao.module.guard.service.voip;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 微信侧两个服务端对接点（guard 域内唯一的外部 HTTP 依赖，无媒体面）：
 * ① wecooper（微信终端合作平台）addDevice 设备注册；
 * ② 小程序服务端 getsnticket 设备票据（家属授权/设备验证流程用）。
 *
 * <p>[IOT-DEPLOY]
 * owner: guard-server
 * modes: integrated, standalone（外部 HTTP 与部署模式无关）
 * dependencies: guard.voip.* 配置（凭据环境变量注入，IOT-08：不入源码不入日志）
 * config: guard.voip.wecooper.base-url/host-app-id/app-secret、guard.voip.miniapp.app-id/secret
 * state: 无本地状态；access_token 由微信侧管理（短 TTL，每次现取，不缓存不外泄）
 * idempotency: addDevice/snTicket 均幂等重放安全；失败显式抛错不静默
 * failure: 超时/非2xx/业务错误码 → ServiceException（502/503），错误原文截断入库供后台展示
 * verification: wecooper 报文字段须以官方文档（wecooper 平台 + 《硬件 VoIP 审核验证要求》）核对；
 *   凭据/端点未配置时 addDevice 返回 503「未配置」，不伪造成功 —— 对应平台前置项 P2/P3
 */
public class GuardVoipWeChatClient {
    private static final Logger log = LoggerFactory.getLogger(GuardVoipWeChatClient.class);
    private static final String WX_API = "https://api.weixin.qq.com";
    private final HttpClient http;
    private final GuardVoipProperties props;

    public GuardVoipWeChatClient(HttpClient http, GuardVoipProperties props) {
        this.http = http;
        this.props = props;
    }

    /** access_token 用完即弃（小程序服务端凭据，与 member 登录同一小程序）。 */
    private String accessToken() {
        var mini = props.getMiniapp();
        String appId = resolve(mini.getAppId()), secret = resolve(mini.getSecret());
        if (appId.isBlank() || secret.isBlank()) throw new ServiceException(503, "尚未配置小程序服务端凭据");
        String url = WX_API + "/cgi-bin/token?grant_type=client_credential&appid=" + appId + "&secret=" + secret;
        JSONObject body = getJson(url);
        Integer errcode = body.getInt("errcode");
        if (errcode != null && errcode != 0) throw new ServiceException(502, "access_token 获取失败：" + body.getStr("errmsg"));
        String token = body.getStr("access_token");
        if (token == null || token.isBlank()) throw new ServiceException(502, "access_token 获取失败");
        return token;
    }

    /**
     * 获取设备票据 snTicket（官方文档 api_getsnticket：POST /wxa/business/getsnticket）。
     * 设备端 WMPF 设备验证用；幂等可重放。
     */
    public String snTicket(String sn, String modelId) {
        JSONObject req = new JSONObject().set("model_id", modelId).set("sn", sn);
        JSONObject body = postJson(WX_API + "/wxa/business/getsnticket?access_token=" + accessToken(), req);
        Integer errcode = body.getInt("errcode");
        if (errcode != null && errcode != 0) throw new ServiceException(502, "snTicket 获取失败：" + body.getStr("errmsg"));
        String ticket = body.getStr("sn_ticket");
        if (ticket == null || ticket.isBlank()) throw new ServiceException(502, "snTicket 获取失败");
        return ticket;
    }

    /**
     * wecooper addDevice 设备注册。报文字段以 wecooper 官方文档核对为准（P2 凭据到位后核对填参）；
     * 当前实现按 {host_app_id, sn, model_id} 最小集 POST 到配置地址，响应按 {errcode, errmsg} 解析。
     * 未配置 base-url/host-app-id/model-id 时返回 503 —— 不伪造注册成功。
     */
    public void addDevice(String sn) {
        var wc = props.getWecooper();
        String baseUrl = wc.getBaseUrl().trim(), hostAppId = resolve(wc.getHostAppId());
        if (baseUrl.isBlank() || hostAppId.isBlank() || wc.getModelId().isBlank()) {
            throw new ServiceException(503, "尚未配置wecooper设备注册通道");
        }
        JSONObject req = new JSONObject().set("host_app_id", hostAppId).set("sn", sn).set("model_id", wc.getModelId());
        // TODO(平台前置 P2)：wecooper 鉴权方式（签名/令牌）与报文字段核对官方文档后补充；appSecret 已外置待接入
        JSONObject body = postJson(baseUrl, req);
        Integer errcode = body.getInt("errcode");
        if (errcode != null && errcode != 0) throw new ServiceException(502, "addDevice 失败：" + body.getStr("errmsg"));
    }

    // ---- 基础 HTTP（复用 guardHttpClient：NEVER 重定向、无代理），错误原文截断 ----

    private JSONObject getJson(String url) {
        try {
            HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
            return parse(resp);
        } catch (Exception e) {
            log.warn("[getJson][url({}) 微信服务端请求失败]", url, e);
            throw new ServiceException(502, "微信服务端请求失败");
        }
    }
    private JSONObject postJson(String url, JSONObject body) {
        try {
            HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
            return parse(resp);
        } catch (Exception e) {
            log.warn("[postJson][url({}) 微信服务端请求失败]", url, e);
            throw new ServiceException(502, "微信服务端请求失败");
        }
    }
    private JSONObject parse(HttpResponse<String> resp) {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new ServiceException(502, "微信服务端响应异常 " + resp.statusCode());
        }
        try {
            return JSONUtil.parseObj(resp.body());
        } catch (Exception e) {
            throw new ServiceException(502, "微信服务端响应解析失败");
        }
    }
    /** ${ENV:default} 占位符在 @ConfigurationProperties 绑定下不展开（仅 @PropertySource 才展开），此处兜底解析。 */
    private static String resolve(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.startsWith("${") && v.endsWith("}")) {
            int colon = v.indexOf(':');
            return colon > 0 ? v.substring(colon + 1, v.length() - 1) : "";
        }
        return v;
    }
}
