package cn.iocoder.yudao.framework.common.util.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Exact-path, JSON-only exchange journal; no authentication headers or frontend feature.
 * [IOT-DEPLOY] Owner injects its own log/table; no cross-module repositories or in-memory state.
 */
public class IntegrationExchangeFilter extends OncePerRequestFilter {
    private final JdbcIntegrationExchangeLog log;
    private final Map<String,String> paths;
    private final Map<String,Long> logTenants;
    private final ObjectMapper json = new ObjectMapper();
    public IntegrationExchangeFilter(JdbcIntegrationExchangeLog log, Map<String,String> paths) {
        this(log, paths, Map.of());
    }
    public IntegrationExchangeFilter(JdbcIntegrationExchangeLog log, Map<String,String> paths, Map<String,Long> logTenants) {
        this.log=log;
        this.paths=Map.copyOf(paths);
        this.logTenants=Map.copyOf(logTenants);
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !paths.containsKey(request.getRequestURI().substring(request.getContextPath().length()));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws IOException,ServletException {
        String endpoint=request.getRequestURI().substring(request.getContextPath().length());
        byte[] body=request.getInputStream().readNBytes(32769);
        boolean oversized=body.length>32768 || request.getContentLengthLong()>32768;
        String raw=new String(body,StandardCharsets.UTF_8);
        String serial=null,report=null;
        try { var tree=json.readTree(raw); serial=tree.path("serialNo").asText(null); report=tree.path("reportId").asText(null); } catch(Exception ignored) { }
        // Query values are forensic input only, never trusted user/tenant identity.
        Map<String,Object> envelope=new LinkedHashMap<>();
        envelope.put("query",request.getParameterMap());
        try { envelope.put("body",json.readTree(JdbcIntegrationExchangeLog.sanitize(raw))); } catch(Exception ignored) { }
        var cached=new ContentCachingResponseWrapper(response);
        JdbcIntegrationExchangeLog.Entry entry;
        try { entry=log.begin("INBOUND",paths.get(endpoint),request.getMethod(),endpoint,logTenants.get(endpoint),serial,report,json.writeValueAsString(envelope)); }
        catch(RuntimeException failure) { unavailable(response); return; }
        String error=null;
        try {
            if(oversized) {
                cached.setStatus(413); cached.setContentType("application/json;charset=UTF-8");
                cached.getWriter().write("{\"code\":\"413\",\"flag\":false,\"message\":\"请求内容过大\"}");
            } else chain.doFilter(replay(request,body),cached);
        } catch(Exception failure) {
            error=failure.getClass().getSimpleName(); cached.reset();
            cached.setStatus(503); cached.setContentType("application/json;charset=UTF-8");
            cached.getWriter().write("{\"code\":\"503\",\"flag\":false,\"message\":\"请求处理失败，请核查原操作结果\"}");
        }
        try {
            log.complete(entry,cached.getStatus(),new String(cached.getContentAsByteArray(),StandardCharsets.UTF_8),error);
            cached.copyBodyToResponse();
        } catch(RuntimeException failure) { response.reset(); unavailable(response); }
    }
    private static HttpServletRequest replay(HttpServletRequest request,byte[] body) {
        return new HttpServletRequestWrapper(request) {
            @Override public ServletInputStream getInputStream() {
                var stream=new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    public int read(){return stream.read();} public boolean isFinished(){return stream.available()==0;}
                    public boolean isReady(){return true;} public void setReadListener(ReadListener ignored){throw new UnsupportedOperationException("Synchronous endpoint");}
                };
            }
            @Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8));}
        };
    }
    private static void unavailable(HttpServletResponse response)throws IOException {
        response.setStatus(503);response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":\"503\",\"flag\":false,\"message\":\"交互记录保存失败，请核查原操作结果，勿重复下发命令\"}");
    }
}
