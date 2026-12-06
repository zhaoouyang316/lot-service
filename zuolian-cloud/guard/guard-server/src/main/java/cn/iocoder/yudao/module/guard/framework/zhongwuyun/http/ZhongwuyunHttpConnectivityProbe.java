package cn.iocoder.yudao.module.guard.framework.zhongwuyun.http;

import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.ProbeResult;
import cn.iocoder.yudao.module.guard.api.integration.dto.GuardConnectivityRespDTO.State;
import cn.iocoder.yudao.module.guard.framework.zhongwuyun.config.ZhongwuyunProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import javax.net.ssl.SSLException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Component
public class ZhongwuyunHttpConnectivityProbe {
    private final ZhongwuyunProperties properties;
    private final HttpClient client;

    public ZhongwuyunHttpConnectivityProbe(ZhongwuyunProperties properties,
                                           @Qualifier("guardHttpClient") HttpClient client) {
        this.properties = properties;
        this.client = client;
    }

    public ProbeResult check() {
        String baseUrl = properties.getHttp().getBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            return new ProbeResult(State.NOT_CONFIGURED, null, "HTTP 地址未配置");
        }
        try {
            URI uri = URI.create(baseUrl);
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            boolean allowedHttp = "http".equalsIgnoreCase(uri.getScheme())
                    && properties.getHttp().isAllowInsecureHttp();
            if ((!https && !allowedHttp) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                return new ProbeResult(State.FAILED, null, "诊断要求无凭证和查询参数的 HTTPS 地址；HTTP 测试须显式启用 allow-insecure-http");
            }
            // 不携带 AK/SK，不跟随重定向，不请求报告，不触发检测。
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(properties.getHttp().getTimeoutSeconds()))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            return new ProbeResult(State.REACHABLE, response.statusCode(),
                    "已收到 HTTP 响应；不代表业务接口或签名鉴权成功");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ProbeResult(State.FAILED, null, "HTTP 诊断被中断");
        } catch (IOException ex) {
            return new ProbeResult(State.FAILED, null, describeTransportFailure(ex));
        } catch (IllegalArgumentException ex) {
            return new ProbeResult(State.FAILED, null, "HTTP 地址或请求配置无效");
        }
    }

    private String describeTransportFailure(IOException failure) {
        // 仅使用异常类型分类，不把可能包含凭证/URL 的原始异常文本返回给调用方。
        if (hasCause(failure, UnknownHostException.class) || hasCause(failure, UnresolvedAddressException.class)) {
            return "HTTP 域名解析失败，请核对测试域名和 DNS 配置";
        }
        if (hasCause(failure, SSLException.class)) {
            return "HTTP TLS 握手或证书校验失败，请核对证书链、域名和 TLS 配置";
        }
        if (hasCause(failure, HttpConnectTimeoutException.class)) {
            return "HTTP 建立连接超时，请确认目标端口可达、网络策略及供应商服务入口";
        }
        if (hasCause(failure, HttpTimeoutException.class)) {
            return "HTTP 请求等待超时，未在规定时间内收到响应";
        }
        if (hasCause(failure, ConnectException.class)) {
            return "HTTP 无法建立连接，请核对服务端口和网络策略";
        }
        return "HTTP 连接失败，请检查 DNS、网络、TLS 与服务地址";
    }

    private boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (int depth = 0; failure != null && depth < 16; depth++, failure = failure.getCause()) {
            if (type.isInstance(failure)) { return true; }
        }
        return false;
    }
}
