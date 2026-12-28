package cn.metro2.toilet;

import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

/**
 * 集成测试公共设施：真实 MySQL + 随机端口 HTTP。
 * 通过会话 Cookie 和 CSRF 头模拟浏览器，避免绕过安全过滤器造成假通过。
 */
public abstract class BaseWebIT {
    protected static final char Q = '"';

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected TestRestTemplate rest;

    private final HttpHeaders sessionHeaders = new HttpHeaders();
    private String csrfToken;

    protected HttpHeaders session() {
        return sessionHeaders;
    }

    protected void ensureAccount(String username, String roleCode, String password, boolean mustChange) {
        String hash = new BCryptPasswordEncoder(10).encode(password);
        jdbcTemplate.update("INSERT INTO admin_user (username, password_hash, display_name, role_code, status, "
                        + "must_change_password, password_updated_at) VALUES (?,?,?,?, 'ACTIVE', ?, NOW()) "
                        + "ON DUPLICATE KEY UPDATE password_hash=?, role_code=?, status='ACTIVE', "
                        + "must_change_password=?, failed_login_count=0, locked_until=NULL",
                username, hash, username, roleCode, mustChange ? 1 : 0,
                hash, roleCode, mustChange ? 1 : 0);
        jdbcTemplate.update("UPDATE admin_session SET revoked_at=NOW() WHERE user_id = "
                + "(SELECT id FROM admin_user WHERE username = ?)", username);
    }

    protected void clearSession() {
        sessionHeaders.remove(HttpHeaders.COOKIE);
        csrfToken = null;
    }

    protected static String jsonLogin(String username, String password) {
        StringBuilder builder = new StringBuilder();
        builder.append('{');
        builder.append(Q).append("username").append(Q).append(':').append(Q).append(username).append(Q).append(',');
        builder.append(Q).append("password").append(Q).append(':').append(Q).append(password).append(Q);
        builder.append('}');
        return builder.toString();
    }

    protected ResponseEntity<String> login(String username, String password) {
        HttpHeaders local = new HttpHeaders();
        local.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = rest.exchange("/api/v1/admin/auth/login", HttpMethod.POST,
                new HttpEntity<String>(jsonLogin(username, password), local), String.class);
        if (response.getStatusCode().is2xxSuccessful()) {
            String cookie = sessionCookie(response.getHeaders());
            if (cookie != null) {
                sessionHeaders.set(HttpHeaders.COOKIE, cookie);
            }
            csrfToken = jsonValue(response.getBody(), "csrfToken");
        }
        return response;
    }

    protected String csrf() {
        return csrfToken;
    }

    private HttpEntity<String> entity(String body, String csrf) {
        HttpHeaders merged = new HttpHeaders();
        merged.putAll(sessionHeaders);
        merged.setContentType(MediaType.APPLICATION_JSON);
        if (csrf != null) {
            merged.set("X-CSRF-Token", csrf);
        }
        return new HttpEntity<String>(body, merged);
    }

    protected ResponseEntity<String> get(String path) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<String>(sessionHeaders), String.class);
    }

    protected ResponseEntity<String> getAnonymous(String path) {
        return rest.exchange(path, HttpMethod.GET, HttpEntity.EMPTY, String.class);
    }

    protected ResponseEntity<String> post(String path, String body) {
        return rest.exchange(path, HttpMethod.POST, entity(body, csrfToken), String.class);
    }

    protected ResponseEntity<String> postWithoutCsrf(String path, String body) {
        return rest.exchange(path, HttpMethod.POST, entity(body, null), String.class);
    }

    protected ResponseEntity<String> postAnonymous(String path, String body) {
        HttpHeaders local = new HttpHeaders();
        local.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<String>(body, local), String.class);
    }

    protected ResponseEntity<String> put(String path, String body) {
        return rest.exchange(path, HttpMethod.PUT, entity(body, csrfToken), String.class);
    }

    private static String sessionCookie(HttpHeaders responseHeaders) {
        List<String> cookies = responseHeaders.get(HttpHeaders.SET_COOKIE);
        if (cookies == null) {
            return null;
        }
        String prefix = "METRO2_SID=";
        for (String cookie : cookies) {
            if (cookie.startsWith(prefix)) {
                return prefix + cookie.substring(prefix.length()).split(";")[0];
            }
        }
        return null;
    }

    /** 极简字段取值，避免为测试再引入 JSON 解析依赖。 */
    protected static String jsonValue(String body, String key) {
        if (body == null) {
            return null;
        }
        String needle = String.valueOf(Q) + key + Q + ":" + Q;
        int start = body.indexOf(needle);
        if (start < 0) {
            return null;
        }
        int from = start + needle.length();
        int end = body.indexOf(Q, from);
        return end < 0 ? null : body.substring(from, end);
    }

    /** 数值字段取值，例如 "assetId":12。 */
    protected static String jsonNumber(String body, String key) {
        if (body == null) {
            return null;
        }
        String needle = String.valueOf(Q) + key + Q + ":";
        int start = body.indexOf(needle);
        if (start < 0) {
            return null;
        }
        int from = start + needle.length();
        int end = from;
        while (end < body.length() && Character.isDigit(body.charAt(end))) {
            end++;
        }
        return end == from ? null : body.substring(from, end);
    }

    protected long idOf(String body, String key) {
        String value = jsonNumber(body, key);
        assertNotNullValue(value, key);
        return Long.parseLong(value);
    }

    private static void assertNotNullValue(String value, String key) {
        if (value == null) {
            throw new IllegalStateException("响应中缺少数值字段 " + key);
        }
    }

    protected static boolean hasKey(String body, String key) {
        return body != null && body.indexOf(String.valueOf(Q) + key + Q) >= 0;
    }

    protected static String field(String body, String key) {
        return jsonValue(body, key);
    }

    protected static String raw(String value) {
        return value == null ? "" : value;
    }
}
