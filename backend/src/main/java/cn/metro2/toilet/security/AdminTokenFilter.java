package cn.metro2.toilet.security;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 保护管理接口的轻量开发期令牌过滤器；正式部署应接入统一身份认证。 */
@Component
public class AdminTokenFilter extends OncePerRequestFilter {
    private static final String HEADER_NAME = "X-Admin-Token";

    @Value("${app.admin-token}")
    private String expectedToken;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/admin/")
                || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String providedToken = request.getHeader(HEADER_NAME);
        if (expectedToken == null || expectedToken.trim().isEmpty()
                || providedToken == null || providedToken.trim().isEmpty()
                || !MessageDigest.isEqual(
                    expectedToken.getBytes(StandardCharsets.UTF_8),
                    providedToken.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"ADMIN_TOKEN_REQUIRED\",\"message\":\"管理接口需要有效的 X-Admin-Token\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
