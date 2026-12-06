package cn.iocoder.yudao.module.guard.controller.callback;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.module.guard.dal.callback.GuardCallbackInbox;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@ConditionalOnProperty(prefix = "guard.zhongwuyun.callback", name = "enabled", havingValue = "true")
@RequestMapping("/v2-pass/guard/report")
public class GuardReportCallbackController {
    private final GuardCallbackInbox inbox;
    private final ObjectMapper mapper;
    public GuardReportCallbackController(GuardCallbackInbox inbox, ObjectMapper mapper) { this.inbox = inbox; this.mapper = mapper; }
    public record Notice(@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,128}") String serialNo,
                         @NotBlank @Size(max=31) String reportId, @NotNull @Min(1) @Max(1) Integer type) { }
    public record Result(@NotBlank @Pattern(regexp="[A-Za-z0-9_.:-]{1,128}") String serialNo,
                         @NotBlank @Size(max=31) String reportId, @NotBlank @Size(max=32) String reportType,
                         @Size(max=2048) String reportUrl, @NotNull @Positive Long timestamp,
                         @NotNull @Pattern(regexp="COMPLETED|FAILED") String status) { }
    public record Ack(String code, boolean flag, String message) {
        public static Ack accepted() { return new Ack("200", true, "回调接收成功"); }
    }
    @PostMapping(value="/notice", consumes="application/json", produces="application/json")
    @PermitAll
    @ApiAccessLog(enable=false)
    public Ack notice(@Valid @RequestBody Notice notice) throws Exception {
        String payload = mapper.writeValueAsString(notice);
        inbox.save(key("NOTICE", notice.serialNo(), notice.reportId(), "1"), "NOTICE", notice.serialNo(), notice.reportId(), payload);
        return Ack.accepted();
    }
    @PostMapping(value="/result", consumes="application/json", produces="application/json")
    @PermitAll
    @ApiAccessLog(enable=false)
    public Ack result(@Valid @RequestBody Result result) throws Exception {
        String url = normalize(result.reportUrl());
        if ("COMPLETED".equals(result.status()) && url.isBlank()) { throw new IllegalArgumentException("缺少报告地址"); }
        var normalized = new Result(result.serialNo(), result.reportId(), result.reportType(), url, result.timestamp(), result.status());
        String payload = mapper.writeValueAsString(normalized);
        // 重试改变时间戳仍视为同一事件；结果状态或URL改变则保留为新事件，不覆盖历史成功。
        inbox.save(key("RESULT", result.serialNo(), result.reportId(), result.reportType(), result.status(), url),
                "RESULT", result.serialNo(), result.reportId(), payload);
        return Ack.accepted();
    }
    private static String normalize(String value) {
        if (value == null || value.isBlank()) { return ""; }
        URI uri = URI.create(value);
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null) { throw new IllegalArgumentException("报告地址格式错误"); }
        // 仅存储，不在回调线程请求该URL；避免由供应商输入触发服务端任意地址访问。
        if ("healthtest.woosleep.cn".equalsIgnoreCase(uri.getHost()) && "https".equalsIgnoreCase(uri.getScheme())) {
            return "http" + value.substring(uri.getScheme().length());
        }
        return value;
    }
    private static String key(String... parts) throws Exception {
        // JSON数组编码消除分隔符歧义；标识长度由SHA-256固定。
        byte[] canonical = new ObjectMapper().writeValueAsBytes(parts);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
    }
}
