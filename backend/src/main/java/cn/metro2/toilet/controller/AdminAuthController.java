package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.security.AdminRole;
import cn.metro2.toilet.security.PasswordPolicy;
import cn.metro2.toilet.security.RequestUtils;
import cn.metro2.toilet.service.AdminAccountService;
import cn.metro2.toilet.service.AdminAccountService.LoginResult;
import cn.metro2.toilet.service.AdminAuditService;
import org.springframework.beans.factory.annotation.Value;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 管理后台登录、退出、当前身份和改密。 */
@RestController
@RequestMapping("/api/v1/admin/auth")
public class AdminAuthController {
    private final AdminAccountService accountService;
    private final AdminAuditService auditService;

    @Value("${app.admin.session-cookie-name:METRO2_SID}")
    private String cookieName;
    @Value("${app.admin.cookie-secure:false}")
    private boolean cookieSecure;

    public AdminAuthController(AdminAccountService accountService, AdminAuditService auditService) {
        this.accountService = accountService;
        this.auditService = auditService;
    }

    public static class LoginRequest {
        private String username;
        private String password;
        public LoginRequest() { }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }

    public static class ChangePasswordRequest {
        private String currentPassword;
        private String newPassword;
        public ChangePasswordRequest() { }
        public String getCurrentPassword() { return currentPassword; }
        public void setCurrentPassword(String currentPassword) { this.currentPassword = currentPassword; }
        public String getNewPassword() { return newPassword; }
        public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest request, HttpServletRequest servletRequest,
                                     HttpServletResponse response) {
        String ip = RequestUtils.clientIp(servletRequest);
        String userAgent = RequestUtils.userAgent(servletRequest);
        LoginResult result = accountService.login(request.getUsername(), request.getPassword(), ip, userAgent);
        if (!result.isSuccess()) {
            auditService.recordLogin(request.getUsername(), "ADMIN_LOGIN", "FAILED", "结果=" + result.getCode());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, result.getMessage());
        }
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(result.getSessionToken(),
                Duration.ofSeconds(result.getExpiresInSeconds())));
        auditService.recordLogin(result.getPrincipal().getUsername(), "ADMIN_LOGIN", "SUCCESS", "登录成功");
        Map<String, Object> body = profile(result.getPrincipal());
        body.put("csrfToken", result.getCsrfToken());
        body.put("expiresInSeconds", result.getExpiresInSeconds());
        return body;
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return profile(cn.metro2.toilet.security.CurrentAdmin.require());
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest servletRequest, HttpServletResponse response) {
        String token = RequestUtils.readCookie(servletRequest, cookieName);
        AdminPrincipal principal = cn.metro2.toilet.security.CurrentAdmin.get();
        accountService.logout(token);
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie("", Duration.ZERO));
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("message", "已退出登录");
        if (principal != null) {
            auditService.record("ADMIN_LOGOUT", "ADMIN_USER", principal.getUsername(), "SUCCESS", null);
        }
        return body;
    }

    @PostMapping("/password")
    public Map<String, Object> changePassword(@RequestBody ChangePasswordRequest request, HttpServletResponse response) {
        AdminPrincipal principal = cn.metro2.toilet.security.CurrentAdmin.require();
        accountService.changeOwnPassword(principal.getUserId(), request.getCurrentPassword(), request.getNewPassword());
        accountService.revokeUserSessions(principal.getUserId());
        response.addHeader(HttpHeaders.SET_COOKIE, buildCookie("", Duration.ZERO));
        auditService.record("ADMIN_PASSWORD_CHANGE", "ADMIN_USER", principal.getUsername(), "SUCCESS",
                "本人修改口令，其他会话已失效");
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("message", "口令已修改，请使用新口令重新登录");
        return body;
    }

    @GetMapping("/roles")
    public List<Map<String, Object>> roles() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (AdminRole role : AdminRole.values()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("code", role.name());
            item.put("label", role.getLabel());
            item.put("permissions", role.getPermissionLabels());
            list.add(item);
        }
        return list;
    }

    @GetMapping("/password-policy")
    public Map<String, Object> passwordPolicy() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("description", PasswordPolicy.describe(accountService.passwordMode()));
        body.put("mode", accountService.passwordMode().name().toLowerCase(Locale.ROOT));
        return body;
    }

    private Map<String, Object> profile(AdminPrincipal principal) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("username", principal.getUsername());
        body.put("displayName", principal.getDisplayName());
        body.put("roleCode", principal.getRole() == null ? null : principal.getRole().name());
        body.put("roleLabel", principal.getRole() == null ? "未分配" : principal.getRole().getLabel());
        body.put("mustChangePassword", principal.isMustChangePassword());
        body.put("legacyToken", principal.isLegacyToken());
        return body;
    }

    private String buildCookie(String value, Duration maxAge) {
        return ResponseCookie.from(cookieName, value == null ? "" : value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/api")
                .sameSite("Strict")
                .maxAge(maxAge)
                .build().toString();
    }
}
