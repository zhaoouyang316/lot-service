package cn.iocoder.yudao.module.guard.framework.zhongwuyun.callback;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 按供应商文档免登录接收回调；限制正文大小，隔离外部声明的用户/租户身份。 */
public class GuardCallbackFilter extends OncePerRequestFilter {
    public static final Set<String> PATHS = Set.of("/v2-pass/guard/report/notice", "/v2-pass/guard/report/result");
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PATHS.contains(request.getRequestURI().substring(request.getContextPath().length()));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getContentLengthLong() > 32768) {
            respond(response, 413, "413", "回调内容过大"); return;
        }
        // 同时对 chunked/无 Content-Length 的请求施加上限；超限时不进入控制器。
        byte[] body = request.getInputStream().readNBytes(32769);
        if (body.length > 32768) { respond(response, 413, "413", "回调内容过大"); return; }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            private boolean hidden(String name) {
                return Set.of("authorization", "login-user", "tenant-id", "visit-tenant-id")
                        .contains(name.toLowerCase(Locale.ROOT));
            }
            @Override public String getHeader(String name) { return hidden(name) ? null : super.getHeader(name); }
            @Override public Enumeration<String> getHeaders(String name) {
                return hidden(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }
            @Override public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(Collections.list(super.getHeaderNames()).stream().filter(n -> !hidden(n)).toList());
            }
            @Override public String getParameter(String name) { return "token".equals(name) ? null : super.getParameter(name); }
            @Override public ServletInputStream getInputStream() {
                var input = new java.io.ByteArrayInputStream(body);
                return new ServletInputStream() {
                    public int read() { return input.read(); }
                    public boolean isFinished() { return input.available() == 0; }
                    public boolean isReady() { return true; }
                    public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("同步回调"); }
                };
            }
            @Override public java.io.BufferedReader getReader() {
                return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
            }
        }, response);
    }
    private static void respond(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status); response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":\"" + code + "\",\"flag\":false,\"message\":\"" + message + "\"}");
    }
}
