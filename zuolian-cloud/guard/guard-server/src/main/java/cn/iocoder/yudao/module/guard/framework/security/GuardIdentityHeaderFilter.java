package cn.iocoder.yudao.module.guard.framework.security;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.web.config.WebProperties;
import cn.iocoder.yudao.module.guard.enums.GuardApiConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;

/** Guard HTTP 入口要求校验真实 Token，不接受仅靠明文 login-user 声明的身份。 */
public class GuardIdentityHeaderFilter extends OncePerRequestFilter {
    private final WebProperties web;
    public GuardIdentityHeaderFilter(WebProperties web) { this.web = web; }
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return !path.startsWith(web.getAdminApi().getPrefix() + "/guard/")
                && !path.startsWith(web.getAppApi().getPrefix() + "/guard/")
                && !path.startsWith(GuardApiConstants.PREFIX + "/");
    }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(new HttpServletRequestWrapper(request) {
            private boolean isIdentity(String name) {
                return SecurityFrameworkUtils.LOGIN_USER_HEADER.equalsIgnoreCase(name);
            }
            @Override public String getHeader(String name) {
                return isIdentity(name) ? null : super.getHeader(name);
            }
            @Override public Enumeration<String> getHeaders(String name) {
                return isIdentity(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }
            @Override public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                        .filter(name -> !isIdentity(name)).toList());
            }
        }, response);
    }
}
