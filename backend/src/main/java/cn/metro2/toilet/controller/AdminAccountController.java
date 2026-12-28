package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.AdminAccountService;
import cn.metro2.toilet.service.AdminAuditService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 管理员账号维护与操作日志查询，仅超级管理员可用。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAccountController {
    private final AdminAccountService accountService;
    private final AdminAuditService auditService;
    private final AdminAccessGuard guard;

    public AdminAccountController(AdminAccountService accountService, AdminAuditService auditService,
                                  AdminAccessGuard guard) {
        this.accountService = accountService;
        this.auditService = auditService;
        this.guard = guard;
    }

    public static class AccountRequest {
        private String username;
        private String displayName;
        private String roleCode;
        private String password;
        private Boolean forcePasswordChange;
        private String status;
        public AccountRequest() { }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getRoleCode() { return roleCode; }
        public void setRoleCode(String roleCode) { this.roleCode = roleCode; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public Boolean getForcePasswordChange() { return forcePasswordChange; }
        public void setForcePasswordChange(Boolean forcePasswordChange) { this.forcePasswordChange = forcePasswordChange; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    @GetMapping("/accounts")
    public List<Map<String, Object>> list() {
        guard.require(AdminPermission.ADMIN_USER_MANAGE);
        return accountService.listAccounts();
    }

    @PostMapping("/accounts")
    public Map<String, Object> create(@RequestBody AccountRequest request) {
        guard.require(AdminPermission.ADMIN_USER_MANAGE);
        boolean force = request.getForcePasswordChange() == null || request.getForcePasswordChange();
        Map<String, Object> created = accountService.createAccount(request.getUsername(), request.getDisplayName(),
                request.getRoleCode(), request.getPassword(), force);
        auditService.record("ADMIN_ACCOUNT_CREATE", "ADMIN_USER", created.get("username"), "SUCCESS",
                "角色=" + created.get("roleCode") + "，首次登录改密=" + force);
        return created;
    }

    @PatchMapping("/accounts/{accountId}")
    public Map<String, Object> update(@PathVariable long accountId, @RequestBody AccountRequest request) {
        guard.require(AdminPermission.ADMIN_USER_MANAGE);
        Map<String, Object> updated = accountService.updateAccount(accountId, request.getStatus(),
                request.getRoleCode(), request.getDisplayName());
        auditService.record("ADMIN_ACCOUNT_UPDATE", "ADMIN_USER", accountId, "SUCCESS",
                "状态=" + updated.get("status") + "，角色=" + updated.get("roleCode"));
        return updated;
    }

    @PostMapping("/accounts/{accountId}/password-reset")
    public Map<String, Object> resetPassword(@PathVariable long accountId, @RequestBody AccountRequest request) {
        guard.require(AdminPermission.ADMIN_USER_MANAGE);
        accountService.resetPassword(accountId, request.getPassword());
        auditService.record("ADMIN_PASSWORD_RESET", "ADMIN_USER", accountId, "SUCCESS",
                "重置口令并使其全部会话失效");
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("message", "口令已重置，该账号需重新登录并修改口令");
        return body;
    }

    @GetMapping("/audit-logs")
    public Map<String, Object> auditLogs(@RequestParam(required = false) String username,
                                         @RequestParam(required = false) String action,
                                         @RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "30") int size) {
        guard.require(AdminPermission.AUDIT_LOG_READ);
        return auditService.query(username, action, from, to, page, size);
    }
}
