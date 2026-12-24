package cn.metro2.toilet.security;

import cn.metro2.toilet.service.AdminAccountService;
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
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

/**
 * 管理接口认证。正式环境使用登录会话 Cookie；
 * 开发期的 X-Admin-Token 只在显式开启时可用，并以 legacy 身份写入操作日志。
 */
@Component
@Order(20)
public class AdminAuthFilter extends OncePerRequestFilter {
    private static final String ADMIN_PREFIX = "/api/v1/admin/";
    private static final String LOGIN_PATH = "/api/v1/admin/auth/login";
    private static final String TOKEN_HEADER = "X-Admin-Token";
    private static final String CSRF_HEADER = "X-CSRF-Token";
    private static final List<String> PASSWORD_FREE_PATHS = Arrays.asList(
            LOGIN_PATH, "/api/v1/admin/auth/logout", "/api/v1/admin/auth/me", "/api/v1/admin/auth/password");

    private final AdminAccountService accountService;

    @Value("${app.admin.session-cookie-name:METRO2_SID}")
    private String cookieName;
    @Value("${app.legacy-admin-token.enabled:false}")
    private boolean legacyTokenEnabled;
    @Value("${app.legacy-admin-token.token:}")
    private String legacyToken;
    @Value("${app.legacy-admin-token.principal-name:legacy-admin-token}")
    private String legacyPrincipalName;

    public AdminAuthFilter(AdminAccountService accountService) {
        this.accountService = accountService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(ADMIN_PREFIX) || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        if (LOGIN_PATH.equals(uri)) {
            chain.doFilter(request, response);
            return;
        }
        String sessionToken = RequestUtils.readCookie(request, cookieName);
        AdminPrincipal principal = accountService.resolveSession(sessionToken);
        boolean legacy = false;
        if (principal == null && legacyTokenEnabled && !isBlank(legacyToken)) {
            String provided = request.getHeader(TOKEN_HEADER);
            if (!isBlank(provided) && MessageDigest.isEqual(
                    legacyToken.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
                principal = new AdminPrincipal(null, legacyPrincipalName, "开发期令牌",
                        AdminRole.SUPER_ADMIN, true, false, null);
                legacy = true;
            }
        }
        if (principal == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "ADMIN_LOGIN_REQUIRED",
                    "请先登录管理后台后再执行该操作");
            return;
        }
        request.setAttribute(CurrentAdmin.REQUEST_ATTRIBUTE, principal);
        CurrentAdmin.set(principal);
        try {
            if (principal.isMustChangePassword() && !PASSWORD_FREE_PATHS.contains(uri)) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                        "该账号需要先修改初始口令");
                return;
            }
            if (!legacy && isUnsafeMethod(request.getMethod())
                    && !accountService.csrfMatches(sessionToken, request.getHeader(CSRF_HEADER))) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "CSRF_TOKEN_INVALID",
                        "缺少或错误的 X-CSRF-Token，请求未被执行");
                return;
            }
            chain.doFilter(request, response);
        } finally {
            CurrentAdmin.clear();
        }
    }

    private static boolean isUnsafeMethod(String method) {
        return "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
