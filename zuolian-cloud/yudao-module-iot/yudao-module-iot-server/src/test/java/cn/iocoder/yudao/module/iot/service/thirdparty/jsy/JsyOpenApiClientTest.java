package cn.iocoder.yudao.module.iot.service.thirdparty.jsy;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 及时优签名客户端核心算法单测（线上文档 v1.1 §3.1）：
 * 签名 = HMAC_SHA256(appSecret, appKey+timestamp+nonce+method+path+bodySha256)，小写 hex；
 * GET 无 body 时 bodySha256 = SHA256("")。
 */
class JsyOpenApiClientTest {

    @Test
    void emptyBodySha256MatchesKnownVector() {
        // SHA-256("") 标准向量
        assertThat(JsyOpenApiClient.sha256Hex(new byte[0]))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    @Test
    void signMatchesIndependentHmacOfDocumentedContent() throws Exception {
        String appKey = "OPEN_TEST_KEY", appSecret = "test-secret";
        String timestamp = "1763400000000", nonce = "abc123def456";
        String method = "POST", path = "/admin-api/jsy/open/subscription/create";
        byte[] body = "{\"callbackUrl\":\"https://x\"}".getBytes(StandardCharsets.UTF_8);

        String actual = JsyOpenApiClient.sign(appSecret, appKey, timestamp, nonce, method, path, body);

        // 独立按文档公式重算（不含实现内部逻辑，仅拼接顺序对照文档）
        String bodySha256 = hex(MessageDigest.getInstance("SHA-256").digest(body));
        String content = appKey + timestamp + nonce + method + path + bodySha256;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = hex(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));

        assertThat(actual).isEqualTo(expected).matches("[0-9a-f]{64}");
    }

    @Test
    void signIsDeterministicAndCaseSensitive() {
        String first = JsyOpenApiClient.sign("k", "ak", "1", "n", "GET", "/p", null);
        String second = JsyOpenApiClient.sign("k", "ak", "1", "n", "GET", "/p", null);
        assertThat(first).isEqualTo(second).matches("[0-9a-f]{64}");
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
