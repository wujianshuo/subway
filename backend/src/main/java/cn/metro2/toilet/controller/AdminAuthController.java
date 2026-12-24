package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.AdminAuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

/** 后台登录接口：账号密码换取管理令牌。 */
@RestController
@RequestMapping("/api/v1/admin/auth")
public class AdminAuthController {
    private final AdminAuthService adminAuthService;

    public AdminAuthController(AdminAuthService adminAuthService) {
        this.adminAuthService = adminAuthService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(adminAuthService.login(body.get("username"), body.get("password")));
        } catch (AdminAuthService.AdminAuthException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", ex.getCode());
            error.put("message", ex.getMessage());
            return ResponseEntity.status(ex.getStatus()).body(error);
        }
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        Object principal = request.getAttribute("adminPrincipal");
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("authenticated", principal != null);
        result.put("principal", principal == null ? "" : principal.toString());
        result.put("expiresInSeconds", adminAuthService.getSessionSeconds());
        return result;
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent().build();
    }
    /** 修改当前登录管理员的密码；身份取自鉴权过滤器写入的请求属性。 */
    @PostMapping("/change-password")
    public ResponseEntity<Map<String, Object>> changePassword(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {
        Object principal = request.getAttribute("adminPrincipal");
        try {
            return ResponseEntity.ok(adminAuthService.changePassword(
                    principal == null ? null : principal.toString(),
                    body.get("oldPassword"),
                    body.get("newPassword")));
        } catch (AdminAuthService.AdminAuthException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", ex.getCode());
            error.put("message", ex.getMessage());
            return ResponseEntity.status(ex.getStatus()).body(error);
        }
    }
}
