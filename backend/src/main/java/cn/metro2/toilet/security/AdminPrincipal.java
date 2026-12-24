package cn.metro2.toilet.security;

import java.util.ArrayList;
import java.util.List;

/** 当前登录管理员。legacyToken 为 true 表示使用开发期令牌入口，正式环境默认关闭。 */
public class AdminPrincipal {
    private final Long userId;
    private final String username;
    private final String displayName;
    private final AdminRole role;
    private final boolean legacyToken;
    private final boolean mustChangePassword;
    private final String sessionId;

    public AdminPrincipal(Long userId, String username, String displayName, AdminRole role,
                          boolean legacyToken, boolean mustChangePassword, String sessionId) {
        this.userId = userId;
        this.username = username;
        this.displayName = displayName;
        this.role = role;
        this.legacyToken = legacyToken;
        this.mustChangePassword = mustChangePassword;
        this.sessionId = sessionId;
    }

    public Long getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public AdminRole getRole() { return role; }
    public boolean isLegacyToken() { return legacyToken; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public String getSessionId() { return sessionId; }

    public boolean allows(AdminPermission permission) {
        return role != null && role.allows(permission);
    }

    /** 用于写入 reviewed_by / verified_by 等字段的操作人标识。 */
    public String identity() {
        return username + "(" + (role == null ? "UNKNOWN" : role.name()) + ")";
    }

    public List<String> permissionCodes() {
        List<String> codes = new ArrayList<String>();
        if (role != null) {
            for (AdminPermission permission : role.getPermissions()) {
                codes.add(permission.name());
            }
        }
        return codes;
    }
}
