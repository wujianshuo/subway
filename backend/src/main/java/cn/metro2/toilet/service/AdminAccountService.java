package cn.metro2.toilet.service;

import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.security.AdminRole;
import cn.metro2.toilet.security.PasswordPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 管理员账号、登录会话与口令策略。
 * 口令只保存 BCrypt 散列；会话令牌只在登录响应中出现一次，库内存 SHA-256 摘要。
 */
@Service
public class AdminAccountService {
    private static final Logger log = LoggerFactory.getLogger(AdminAccountService.class);
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9._-]{3,64}$");
    /** 登录名不存在时也执行一次散列比对，降低账号枚举风险。 */
    private static final String DUMMY_HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final JdbcTemplate jdbcTemplate;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);
    private final SecureRandom random = new SecureRandom();

    @Value("${app.admin.max-failed-logins:5}")
    private int maxFailedLogins;
    @Value("${app.admin.lock-minutes:15}")
    private int lockMinutes;
    @Value("${app.admin.session-ttl-minutes:480}")
    private int sessionTtlMinutes;

    /** strict（默认）或 relaxed；写错值按 strict 处理。 */
    @Value("${app.admin.password-policy:strict}")
    private String passwordPolicyRaw;

    /** 供接口层提示文案使用，返回当前生效档位。 */
    public PasswordPolicy.Mode passwordMode() {
        return PasswordPolicy.Mode.from(passwordPolicyRaw);
    }

    public AdminAccountService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 登录结果，code 取值 OK / BAD_CREDENTIALS / LOCKED / DISABLED。 */
    public static class LoginResult {
        private final String code;
        private final String message;
        private final AdminPrincipal principal;
        private final String sessionToken;
        private final String csrfToken;
        private final long expiresInSeconds;

        LoginResult(String code, String message, AdminPrincipal principal, String sessionToken,
                    String csrfToken, long expiresInSeconds) {
            this.code = code;
            this.message = message;
            this.principal = principal;
            this.sessionToken = sessionToken;
            this.csrfToken = csrfToken;
            this.expiresInSeconds = expiresInSeconds;
        }

        public boolean isSuccess() { return "OK".equals(code); }
        public String getCode() { return code; }
        public String getMessage() { return message; }
        public AdminPrincipal getPrincipal() { return principal; }
        public String getSessionToken() { return sessionToken; }
        public String getCsrfToken() { return csrfToken; }
        public long getExpiresInSeconds() { return expiresInSeconds; }
    }

    @Transactional
    public LoginResult login(String username, String password, String clientIp, String userAgent) {
        String name = username == null ? "" : username.trim().toLowerCase();
        Map<String, Object> row = findByUsername(name);
        if (row == null) {
            encoder.matches(password == null ? "" : password, DUMMY_HASH);
            return new LoginResult("BAD_CREDENTIALS", "登录名或口令不正确", null, null, null, 0);
        }
        long userId = ((Number) row.get("id")).longValue();
        Long lockedUntil = toEpochMillis(row.get("locked_until"));
        if (lockedUntil != null && lockedUntil > System.currentTimeMillis()) {
            return new LoginResult("LOCKED", "账号已临时锁定，请稍后再试或联系超级管理员", null, null, null, 0);
        }
        if (!"ACTIVE".equals(String.valueOf(row.get("status")))) {
            return new LoginResult("DISABLED", "该账号已停用", null, null, null, 0);
        }
        if (!encoder.matches(password == null ? "" : password, String.valueOf(row.get("password_hash")))) {
            registerFailure(userId, row);
            return new LoginResult("BAD_CREDENTIALS", "登录名或口令不正确", null, null, null, 0);
        }
        jdbcTemplate.update("UPDATE admin_user SET failed_login_count=0, locked_until=NULL, last_login_at=NOW(), "
                + "last_login_ip=?, updated_at=NOW() WHERE id=?", truncate(clientIp, 64), userId);
        return openSession(userId, row, clientIp, userAgent);
    }

    private LoginResult openSession(long userId, Map<String, Object> row, String clientIp, String userAgent) {
        String sessionToken = randomHex(32);
        String csrfToken = randomHex(32);
        jdbcTemplate.update("INSERT INTO admin_session (session_hash, user_id, csrf_token, ip_address, user_agent, "
                        + "expires_at) VALUES (?,?,?,?,?,DATE_ADD(NOW(), INTERVAL ? MINUTE))",
                sha256Hex(sessionToken), userId, csrfToken, truncate(clientIp, 64), truncate(userAgent, 300),
                sessionTtlMinutes);
        AdminRole role = AdminRole.fromCode(String.valueOf(row.get("role_code")));
        AdminPrincipal principal = new AdminPrincipal(userId, String.valueOf(row.get("username")),
                String.valueOf(row.get("display_name")), role, false, truthy(row.get("must_change_password")),
                sha256Hex(sessionToken));
        return new LoginResult("OK", null, principal, sessionToken, csrfToken, sessionTtlMinutes * 60L);
    }

    private void registerFailure(long userId, Map<String, Object> row) {
        int failed = row.get("failed_login_count") == null ? 0 : ((Number) row.get("failed_login_count")).intValue();
        failed = failed + 1;
        if (failed >= maxFailedLogins) {
            jdbcTemplate.update("UPDATE admin_user SET failed_login_count=0, "
                    + "locked_until=DATE_ADD(NOW(), INTERVAL ? MINUTE), updated_at=NOW() WHERE id=?", lockMinutes, userId);
            log.warn("管理员账号连续登录失败达到上限，已临时锁定 userId={}", userId);
        } else {
            jdbcTemplate.update("UPDATE admin_user SET failed_login_count=?, updated_at=NOW() WHERE id=?", failed, userId);
        }
    }

    public AdminPrincipal resolveSession(String sessionToken) {
        if (sessionToken == null || sessionToken.trim().isEmpty()) {
            return null;
        }
        String hash = sha256Hex(sessionToken.trim());
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT s.id AS sid, s.expires_at, s.revoked_at, u.id AS uid, u.username, u.display_name, "
                            + "u.role_code, u.status, u.must_change_password FROM admin_session s "
                            + "JOIN admin_user u ON u.id = s.user_id WHERE s.session_hash = ?", hash);
            if (row.get("revoked_at") != null) {
                return null;
            }
            Long expiresAt = toEpochMillis(row.get("expires_at"));
            if (expiresAt == null || expiresAt <= System.currentTimeMillis()) {
                return null;
            }
            if (!"ACTIVE".equals(String.valueOf(row.get("status")))) {
                return null;
            }
            touchSession((Number) row.get("sid"));
            AdminRole role = AdminRole.fromCode(String.valueOf(row.get("role_code")));
            return new AdminPrincipal(((Number) row.get("uid")).longValue(), String.valueOf(row.get("username")),
                    String.valueOf(row.get("display_name")), role, false, truthy(row.get("must_change_password")), hash);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

    /** 最后活动时间最多每分钟落库一次，避免每个后台请求都写数据库。 */
    private void touchSession(Number sessionId) {
        if (sessionId == null) {
            return;
        }
        jdbcTemplate.update("UPDATE admin_session SET last_seen_at=NOW() WHERE id=? "
                + "AND last_seen_at < DATE_SUB(NOW(), INTERVAL 60 SECOND)", sessionId);
    }

    @Transactional
    public void logout(String sessionToken) {
        if (sessionToken == null || sessionToken.trim().isEmpty()) {
            return;
        }
        jdbcTemplate.update("UPDATE admin_session SET revoked_at=NOW() WHERE session_hash=? AND revoked_at IS NULL",
                sha256Hex(sessionToken.trim()));
    }

    @Transactional
    public void revokeUserSessions(long userId) {
        jdbcTemplate.update("UPDATE admin_session SET revoked_at=NOW() WHERE user_id=? AND revoked_at IS NULL", userId);
    }

    public boolean csrfMatches(String sessionToken, String providedCsrf) {
        if (sessionToken == null || sessionToken.trim().isEmpty() || providedCsrf == null || providedCsrf.trim().isEmpty()) {
            return false;
        }
        try {
            String stored = jdbcTemplate.queryForObject(
                    "SELECT csrf_token FROM admin_session WHERE session_hash = ? AND revoked_at IS NULL "
                            + "AND expires_at > NOW()", String.class, sha256Hex(sessionToken.trim()));
            return stored != null && MessageDigest.isEqual(
                    stored.getBytes(StandardCharsets.UTF_8), providedCsrf.trim().getBytes(StandardCharsets.UTF_8));
        } catch (EmptyResultDataAccessException exception) {
            return false;
        }
    }

    public int countAccounts() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM admin_user", Integer.class);
        return count == null ? 0 : count;
    }

    public List<Map<String, Object>> listAccounts() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, username, display_name AS displayName, role_code AS roleCode, status, "
                        + "must_change_password AS mustChangePassword, last_login_at AS lastLoginAt, "
                        + "last_login_ip AS lastLoginIp, password_updated_at AS passwordUpdatedAt, created_at AS createdAt "
                        + "FROM admin_user ORDER BY id");
        for (Map<String, Object> row : rows) {
            AdminRole role = AdminRole.fromCode(String.valueOf(row.get("roleCode")));
            row.put("roleLabel", role == null ? row.get("roleCode") : role.getLabel());
        }
        return rows;
    }

    @Transactional
    public Map<String, Object> createAccount(String username, String displayName, String roleCode,
                                             String password, boolean forcePasswordChange) {
        String name = username == null ? "" : username.trim().toLowerCase();
        if (!USERNAME_PATTERN.matcher(name).matches()) {
            throw badRequest("登录名只允许小写字母、数字和 . _ -，长度3到64位");
        }
        if (displayName == null || displayName.trim().isEmpty() || displayName.trim().length() > 100) {
            throw badRequest("显示姓名必填，且不超过100字");
        }
        AdminRole role = AdminRole.fromCode(roleCode);
        if (role == null) {
            throw badRequest("角色无效，可选：" + roleOptions());
        }
        List<String> problems = PasswordPolicy.check(name, password, passwordMode());
        if (!problems.isEmpty()) {
            throw badRequest(join(problems, "；"));
        }
        try {
            jdbcTemplate.update("INSERT INTO admin_user (username, password_hash, display_name, role_code, status, "
                            + "must_change_password, password_updated_at) VALUES (?,?,?,?, 'ACTIVE', ?, NOW())",
                    name, encoder.encode(password), displayName.trim(), role.name(), forcePasswordChange ? 1 : 0);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该登录名已存在");
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("username", name);
        result.put("roleCode", role.name());
        result.put("mustChangePassword", forcePasswordChange);
        return result;
    }

    @Transactional
    public Map<String, Object> updateAccount(long accountId, String status, String roleCode, String displayName) {
        Map<String, Object> row = loadAccount(accountId);
        if (status != null && !"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw badRequest("status 只能是 ACTIVE 或 DISABLED");
        }
        AdminRole newRole = null;
        if (roleCode != null) {
            newRole = AdminRole.fromCode(roleCode);
            if (newRole == null) {
                throw badRequest("角色无效，可选：" + roleOptions());
            }
        }
        boolean wasSuperAdmin = AdminRole.SUPER_ADMIN.name().equals(String.valueOf(row.get("role_code")));
        boolean staysSuperAdmin = newRole == null ? wasSuperAdmin : newRole == AdminRole.SUPER_ADMIN;
        boolean staysActive = status == null ? "ACTIVE".equals(String.valueOf(row.get("status"))) : "ACTIVE".equals(status);
        if (wasSuperAdmin && !(staysSuperAdmin && staysActive) && countActiveSuperAdmins() <= 1) {
            throw badRequest("系统必须保留至少一个可用的超级管理员，请先设置其他超级管理员");
        }
        List<String> sets = new ArrayList<String>();
        List<Object> args = new ArrayList<Object>();
        if (status != null) {
            sets.add("status=?");
            args.add(status);
        }
        if (newRole != null) {
            sets.add("role_code=?");
            args.add(newRole.name());
        }
        if (displayName != null && !displayName.trim().isEmpty()) {
            sets.add("display_name=?");
            args.add(displayName.trim());
        }
        if (sets.isEmpty()) {
            throw badRequest("没有需要修改的内容");
        }
        sets.add("updated_at=NOW()");
        args.add(accountId);
        jdbcTemplate.update("UPDATE admin_user SET " + join(sets, ", ") + " WHERE id=?", args.toArray());
        if ("DISABLED".equals(status) || newRole != null) {
            revokeUserSessions(accountId);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("accountId", accountId);
        result.put("status", status == null ? row.get("status") : status);
        result.put("roleCode", newRole == null ? row.get("role_code") : newRole.name());
        return result;
    }

    @Transactional
    public void resetPassword(long accountId, String newPassword) {
        loadAccount(accountId);
        List<String> problems = PasswordPolicy.check(null, newPassword, passwordMode());
        if (!problems.isEmpty()) {
            throw badRequest(join(problems, "；"));
        }
        jdbcTemplate.update("UPDATE admin_user SET password_hash=?, must_change_password=1, failed_login_count=0, "
                + "locked_until=NULL, password_updated_at=NOW(), updated_at=NOW() WHERE id=?",
                encoder.encode(newPassword), accountId);
        revokeUserSessions(accountId);
    }

    @Transactional
    public void changeOwnPassword(long accountId, String currentPassword, String newPassword) {
        Map<String, Object> row = loadAccount(accountId);
        if (!encoder.matches(currentPassword == null ? "" : currentPassword, String.valueOf(row.get("password_hash")))) {
            throw badRequest("当前口令不正确");
        }
        List<String> problems = PasswordPolicy.check(String.valueOf(row.get("username")), newPassword, passwordMode());
        if (!problems.isEmpty()) {
            throw badRequest(join(problems, "；"));
        }
        if (encoder.matches(newPassword, String.valueOf(row.get("password_hash")))) {
            throw badRequest("新口令不能与当前口令相同");
        }
        jdbcTemplate.update("UPDATE admin_user SET password_hash=?, must_change_password=0, password_updated_at=NOW(), "
                + "updated_at=NOW() WHERE id=?", encoder.encode(newPassword), accountId);
    }

    public String encodePassword(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    private Map<String, Object> loadAccount(long accountId) {
        try {
            return jdbcTemplate.queryForMap("SELECT id, username, display_name, role_code, status, password_hash, "
                    + "must_change_password FROM admin_user WHERE id=?", accountId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "管理员账号不存在");
        }
    }

    private int countActiveSuperAdmins() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_user WHERE role_code = ? AND status = 'ACTIVE'",
                Integer.class, AdminRole.SUPER_ADMIN.name());
        return count == null ? 0 : count;
    }

    private Map<String, Object> findByUsername(String username) {
        try {
            return jdbcTemplate.queryForMap("SELECT id, username, display_name, role_code, status, password_hash, "
                    + "failed_login_count, locked_until, must_change_password FROM admin_user WHERE username = ?", username);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

    private String roleOptions() {
        List<String> codes = new ArrayList<String>();
        for (AdminRole role : AdminRole.values()) {
            codes.add(role.name() + "=" + role.getLabel());
        }
        return join(codes, "、");
    }

    /** MySQL 驱动可能返回 LocalDateTime 或 Timestamp，统一转成毫秒时间戳再比较。 */
    private static Long toEpochMillis(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) value).getTime();
        }
        if (value instanceof java.time.LocalDateTime) {
            return ((java.time.LocalDateTime) value).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        if (value instanceof java.time.OffsetDateTime) {
            return ((java.time.OffsetDateTime) value).toInstant().toEpochMilli();
        }
        if (value instanceof java.util.Date) {
            return ((java.util.Date) value).getTime();
        }
        return null;
    }

    private static boolean truthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static String join(List<String> values, String separator) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                builder.append(separator);
            }
            builder.append(values.get(i));
        }
        return builder.toString();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static String truncate(String value, int limit) {
        if (value == null) {
            return null;
        }
        return value.length() <= limit ? value : value.substring(0, limit);
    }

    private String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return toHex(buffer);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算会话摘要", exception);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            String hex = Integer.toHexString(b & 0xFF);
            if (hex.length() == 1) {
                builder.append('0');
            }
            builder.append(hex);
        }
        return builder.toString();
    }
}
