package cn.metro2.toilet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 后台账号鉴权：密码用 BCrypt 存储，登录成功签发带过期时间的 HMAC 签名令牌。 */
@Service
public class AdminAuthService {
    private static final Logger log = LoggerFactory.getLogger(AdminAuthService.class);
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int LOCK_MINUTES = 15;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String bootstrapUsername;
    private final String bootstrapPassword;
    private final String legacyToken;
    private final long sessionSeconds;
    private final byte[] secret;
    private boolean accountTableReady;

    public AdminAuthService(JdbcTemplate jdbc,
                            @Value("${app.admin-username:}") String bootstrapUsername,
                            @Value("${app.admin-password:}") String bootstrapPassword,
                            @Value("${app.admin-token:}") String legacyToken,
                            @Value("${app.admin-session-hours:8}") long sessionHours) {
        this.jdbc = jdbc;
        this.bootstrapUsername = bootstrapUsername == null ? "" : bootstrapUsername.trim();
        this.bootstrapPassword = bootstrapPassword == null ? "" : bootstrapPassword;
        this.legacyToken = legacyToken == null ? "" : legacyToken.trim();
        this.sessionSeconds = Math.max(1L, sessionHours) * 3600L;
        if (this.legacyToken.isEmpty()) {
            byte[] random = new byte[32];
            RANDOM.nextBytes(random);
            this.secret = random;
            log.warn("未设置 ADMIN_API_TOKEN：登录令牌改用随机密钥签名，后端每次重启都会使已登录会话失效。");
        } else {
            this.secret = this.legacyToken.getBytes(StandardCharsets.UTF_8);
        }
    }

    /** 按环境变量确保管理员账号存在；不会覆盖已有账号的密码。 */
    @PostConstruct
    public void ensureBootstrapAccount() {
        try {
            jdbc.queryForObject("select count(*) from admin_user", Integer.class);
            accountTableReady = true;
        } catch (DataAccessException ex) {
            accountTableReady = false;
            log.error("admin_user 表不存在，后台账号登录不可用。请先执行 database/init/006_admin_account.sql。");
            return;
        }
        if (bootstrapUsername.isEmpty() || bootstrapPassword.isEmpty()) {
            log.info("未配置 ADMIN_USERNAME / ADMIN_PASSWORD：跳过管理员账号初始化。");
            return;
        }
        Integer existing = jdbc.queryForObject("select count(*) from admin_user where username = ?", Integer.class, bootstrapUsername);
        if (existing != null && existing > 0) {
            log.info("后台账号 {} 已存在，保留其原有密码。", bootstrapUsername);
            return;
        }
        jdbc.update("insert into admin_user (username, password_hash, display_name, role) values (?, ?, ?, 'ADMIN')",
                bootstrapUsername, encoder.encode(bootstrapPassword), bootstrapUsername);
        log.info("已创建后台账号 {}（数据库中仅保存 BCrypt 哈希）。", bootstrapUsername);
    }

    public Map<String, Object> login(String username, String password) {
        if (!accountTableReady) {
            throw new AdminAuthException(503, "ADMIN_STORE_UNAVAILABLE", "后台账号库未就绪：请先执行迁移 006_admin_account.sql。");
        }
        String name = username == null ? "" : username.trim();
        if (name.isEmpty() || password == null || password.isEmpty()) {
            throw new AdminAuthException(401, "INVALID_CREDENTIALS", "请输入账号和密码。");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, username, password_hash, display_name, role, status, failed_attempts, locked_until, token_version"
                        + " from admin_user where username = ?", name);
        if (rows.isEmpty()) {
            throw new AdminAuthException(401, "INVALID_CREDENTIALS", "账号或密码不正确。");
        }
        Map<String, Object> row = rows.get(0);
        if (!"ACTIVE".equals(String.valueOf(row.get("status")))) {
            throw new AdminAuthException(403, "ACCOUNT_DISABLED", "该账号已停用，请联系系统管理员。");
        }
        Timestamp lockedUntil = (Timestamp) row.get("locked_until");
        if (lockedUntil != null && lockedUntil.toInstant().isAfter(Instant.now())) {
            throw new AdminAuthException(429, "ACCOUNT_LOCKED", "连续登录失败次数过多，账号临时锁定，请于 " + lockedUntil + " 后重试。");
        }
        long id = ((Number) row.get("id")).longValue();
        String hash = row.get("password_hash") == null ? null : String.valueOf(row.get("password_hash"));
        if (hash == null || !encoder.matches(password, hash)) {
            int failed = row.get("failed_attempts") == null ? 1 : ((Number) row.get("failed_attempts")).intValue() + 1;
            if (failed >= MAX_FAILED_ATTEMPTS) {
                jdbc.update("update admin_user set failed_attempts = ?, locked_until = DATE_ADD(NOW(), INTERVAL ? MINUTE) where id = ?",
                        failed, LOCK_MINUTES, id);
                throw new AdminAuthException(429, "ACCOUNT_LOCKED", "账号或密码不正确；连续失败 " + failed + " 次已临时锁定 " + LOCK_MINUTES + " 分钟。");
            }
            jdbc.update("update admin_user set failed_attempts = ? where id = ?", failed, id);
            throw new AdminAuthException(401, "INVALID_CREDENTIALS", "账号或密码不正确。");
        }
        jdbc.update("update admin_user set failed_attempts = 0, locked_until = null, last_login_at = NOW() where id = ?", id);
        int tokenVersion = row.get("token_version") == null ? 0 : ((Number) row.get("token_version")).intValue();
        String token = issueToken(name, tokenVersion);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("token", token);
        result.put("tokenType", "X-Admin-Token");
        result.put("expiresInSeconds", sessionSeconds);
        result.put("username", name);
        result.put("displayName", row.get("display_name") == null ? name : String.valueOf(row.get("display_name")));
        result.put("role", row.get("role") == null ? "REVIEWER" : String.valueOf(row.get("role")));
        log.info("后台账号 {} 登录成功。", name);
        return result;
    }

    /** 返回令牌对应的账号名；无效或过期返回 null。 */
    public String authenticate(String token) {
        if (token == null || token.trim().isEmpty()) {
            return null;
        }
        String value = token.trim();
        if (!legacyToken.isEmpty() && MessageDigest.isEqual(
                legacyToken.getBytes(StandardCharsets.UTF_8), value.getBytes(StandardCharsets.UTF_8))) {
            return "legacy-token";
        }
        int dot = value.lastIndexOf('.');
        if (dot <= 0 || dot == value.length() - 1) {
            return null;
        }
        String payload = value.substring(0, dot);
        String signature = value.substring(dot + 1);
        if (!MessageDigest.isEqual(base64Url(hmac(payload)).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
            String[] parts = decoded.split(":");
            if (parts.length != 4) {
                return null;
            }
            if (Long.parseLong(parts[1]) < Instant.now().getEpochSecond()) {
                return null;
            }
            Integer currentVersion = readTokenVersion(parts[0]);
            if (currentVersion == null || !String.valueOf(currentVersion).equals(parts[3])) {
                return null;
            }
            return parts[0];
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public long getSessionSeconds() {
        return sessionSeconds;
    }

    private Integer readTokenVersion(String username) {
        if (!accountTableReady) {
            return null;
        }
        try {
            List<Integer> values = jdbc.queryForList(
                    "select token_version from admin_user where username = ?", Integer.class, username);
            return values.isEmpty() ? null : values.get(0);
        } catch (DataAccessException ex) {
            log.error("读取 admin_user.token_version 失败，请确认迁移 008_admin_token_version.sql 已执行。");
            return null;
        }
    }

    private String issueToken(String username, int tokenVersion) {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        long expiresAt = Instant.now().getEpochSecond() + sessionSeconds;
        String raw = username + ":" + expiresAt + ":"
                + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce) + ":" + tokenVersion;
        String payload = base64Url(raw.getBytes(StandardCharsets.UTF_8));
        return payload + "." + base64Url(hmac(payload));
    }

    private byte[] hmac(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("无法签发管理令牌", ex);
        }
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 修改管理员密码：先校验原密码，再以 BCrypt 重存，并递增 token_version 让此前签发的令牌立即失效。
     */
    public Map<String, Object> changePassword(String principal, String oldPassword, String newPassword) {
        if (!accountTableReady) {
            throw new AdminAuthException(503, "ADMIN_STORE_UNAVAILABLE", "后台账号库未就绪：请先执行迁移 006 与 008。");
        }
        if (principal == null || principal.trim().isEmpty()) {
            throw new AdminAuthException(401, "ADMIN_LOGIN_REQUIRED", "请先登录后台。");
        }
        if ("legacy-token".equals(principal)) {
            throw new AdminAuthException(403, "LEGACY_TOKEN_NOT_ALLOWED", "静态令牌无法改密码，请用管理员账号登录后再试。");
        }
        if (oldPassword == null || oldPassword.isEmpty() || newPassword == null || newPassword.isEmpty()) {
            throw new AdminAuthException(400, "INVALID_PAYLOAD", "请同时填写原密码和新密码。");
        }
        if (newPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new AdminAuthException(400, "WEAK_PASSWORD", "新密码至少需要 " + MIN_PASSWORD_LENGTH + " 位。");
        }
        if (newPassword.equals(oldPassword)) {
            throw new AdminAuthException(400, "PASSWORD_UNCHANGED", "新密码不能与原密码相同。建议至少混合字母和数字。");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, password_hash, token_version from admin_user where username = ?", principal);
        if (rows.isEmpty()) {
            throw new AdminAuthException(404, "ACCOUNT_NOT_FOUND", "当前登录账号已不存在，请重新登录。");
        }
        Map<String, Object> row = rows.get(0);
        String hash = row.get("password_hash") == null ? null : String.valueOf(row.get("password_hash"));
        if (hash == null || !encoder.matches(oldPassword, hash)) {
            log.warn("后台账号 {} 修改密码失败：原密码不正确。", principal);
            throw new AdminAuthException(401, "INVALID_CREDENTIALS", "原密码不正确。");
        }
        long id = ((Number) row.get("id")).longValue();
        int nextVersion = (row.get("token_version") == null ? 0 : ((Number) row.get("token_version")).intValue()) + 1;
        jdbc.update("update admin_user set password_hash = ?, token_version = ?, failed_attempts = 0, locked_until = null where id = ?",
                encoder.encode(newPassword), nextVersion, id);
        log.info("后台账号 {} 密码已更新，此前签发的登录令牌全部失效。", principal);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("changed", true);
        result.put("username", principal);
        result.put("sessionsInvalidated", true);
        result.put("storedAs", "BCrypt");
        result.put("nextLoginNote", "当前令牌已失效，请用新密码重新登录。");
        return result;
    }

    /** 登录失败信号，携带 HTTP 状态与错误码。 */
    public static class AdminAuthException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int status;
        private final String code;

        public AdminAuthException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }
    }
}