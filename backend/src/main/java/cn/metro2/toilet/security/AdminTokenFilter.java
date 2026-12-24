package cn.metro2.toilet.security;

import cn.metro2.toilet.service.AdminAuthService;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.DispatcherType;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 保护后台管理接口的鉴权过滤器；登录与注销入口本身放行。正式部署应接入统一身份认证。 */
@Component
public class AdminTokenFilter extends OncePerRequestFilter {
    private static final String TOKEN_HEADER = "X-Admin-Token";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String LOGIN_PATH = "/api/v1/admin/auth/login";
    private static final String LOGOUT_PATH = "/api/v1/admin/auth/logout";

    private final AdminAuthService adminAuthService;

    public AdminTokenFilter(AdminAuthService adminAuthService) {
        this.adminAuthService = adminAuthService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            return true;
        }
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        if (LOGIN_PATH.equals(uri) || LOGOUT_PATH.equals(uri)) {
            return true;
        }
        return !uri.startsWith("/api/v1/admin/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String provided = request.getHeader(TOKEN_HEADER);
        if (provided == null || provided.trim().isEmpty()) {
            String authorization = request.getHeader("Authorization");
            if (authorization != null && authorization.startsWith(BEARER_PREFIX)) {
                provided = authorization.substring(BEARER_PREFIX.length());
            }
        }
        String principal = adminAuthService.authenticate(provided);
        if (principal == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"ADMIN_LOGIN_REQUIRED\",\"message\":\"管理接口需要有效登录令牌，请先使用管理员账号登录。\"}");
            return;
        }
        request.setAttribute("adminPrincipal", principal);
        filterChain.doFilter(request, response);
    }
}