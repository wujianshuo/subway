package cn.metro2.toilet.security;

import cn.metro2.toilet.service.AdminAuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** 接口层权限入口：未登录返回401，无权限返回403，两种情况都留痕。 */
@Component
public class AdminAccessGuard {
    private final AdminAuditService auditService;

    public AdminAccessGuard(AdminAuditService auditService) {
        this.auditService = auditService;
    }

    public AdminPrincipal require(AdminPermission permission) {
        AdminPrincipal principal = CurrentAdmin.require();
        if (!principal.allows(permission)) {
            auditService.record("ACCESS_DENIED", permission.name(), null, "DENIED",
                    "角色 " + (principal.getRole() == null ? "未分配" : principal.getRole().name()) + " 无权执行该操作");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "当前账号没有该操作权限：" + permission.getLabel());
        }
        return principal;
    }
}
