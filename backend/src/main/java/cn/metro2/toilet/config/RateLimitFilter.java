package cn.metro2.toilet.config;

import cn.metro2.toilet.security.RateLimiter;
import cn.metro2.toilet.security.RequestUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 接口访问频率限制。按路径分档，登录和纠错提交更严格。 */
@Component
@Order(10)
public class RateLimitFilter extends OncePerRequestFilter {
    private static final int RETRY_AFTER_SECONDS = 60;

    private final RateLimiter rateLimiter = new RateLimiter();

    @Value("${app.rate-limit.enabled:true}")
    private boolean enabled;
    @Value("${app.rate-limit.public-per-minute:300}")
    private int publicPerMinute;
    @Value("${app.rate-limit.admin-per-minute:120}")
    private int adminPerMinute;
    @Value("${app.rate-limit.login-per-minute:10}")
    private int loginPerMinute;
    @Value("${app.rate-limit.feedback-per-minute:6}")
    private int feedbackPerMinute;
    @Value("${app.rate-limit.media-per-minute:30}")
    private int mediaPerMinute;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!enabled || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        String uri = request.getRequestURI();
        if (!uri.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        int limit;
        if ("/api/v1/admin/auth/login".equals(uri)) {
            limit = loginPerMinute;
        } else if ("/api/v1/feedback".equals(uri)) {
            limit = feedbackPerMinute;
        } else if (uri.startsWith("/api/v1/admin/media") || uri.startsWith("/api/v1/admin/photo-assets")) {
            limit = mediaPerMinute;
        } else if (uri.startsWith("/api/v1/admin/")) {
            limit = adminPerMinute;
        } else {
            limit = publicPerMinute;
        }
        String ip = RequestUtils.clientIp(request);
        String key = (ip == null ? "unknown" : ip) + "|" + uri;
        if (!rateLimiter.tryAcquire(key, limit, System.currentTimeMillis())) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(RETRY_AFTER_SECONDS));
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"请求过于频繁，请稍后再试\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
