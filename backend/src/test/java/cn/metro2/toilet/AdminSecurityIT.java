package cn.metro2.toilet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 管理后台认证、会话、CSRF 和角色边界。使用随机端口走完整过滤器链。 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminSecurityIT extends BaseWebIT {
    private static final String SUPER = "it_super";
    private static final String REVIEWER = "it_reviewer";
    private static final String PUBLISHER = "it_publisher";
    private static final String PWD = "ItSuper2026pwd";

    @BeforeEach
    void prepare() {
        ensureAccount(SUPER, "SUPER_ADMIN", PWD, false);
        ensureAccount(REVIEWER, "DATA_REVIEWER", "ItReview2026pwd", false);
        ensureAccount(PUBLISHER, "PUBLISH_REVIEWER", "ItPublish2026pwd", false);
        clearSession();
    }

    @Test
    void 未登录不能执行任何管理操作() {
        assertEquals(HttpStatus.UNAUTHORIZED, get("/api/v1/admin/accounts").getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, get("/api/v1/admin/review/fragments").getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED,
                postAnonymous("/api/v1/admin/review/facilities/1/publish",
                        "{\"verificationNote\":\"x\",\"confirmedCurrent\":true}").getStatusCode());
    }

    @Test
    void 开发期令牌默认不能进入管理接口() {
        ResponseEntity<String> response = get("/api/v1/admin/data-sources");
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void 会话Cookie为HttpOnly且SameSite严格() {
        ResponseEntity<String> response = login(SUPER, PWD);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.contains("HttpOnly"), cookie);
        assertTrue(cookie.toLowerCase().contains("samesite=strict"), cookie);
        assertTrue(cookie.toLowerCase().contains("path=/api"), cookie);
    }

    @Test
    void 连续登录失败会临时锁定账号() {
        ensureAccount("it_lockme", "DATA_REVIEWER", "ItLock2026pwdX", false);
        for (int i = 0; i < 3; i++) {
            assertEquals(HttpStatus.UNAUTHORIZED,
                    postAnonymous("/api/v1/admin/auth/login", jsonLogin("it_lockme", "WrongPassword2026")).getStatusCode());
        }
        ResponseEntity<String> locked = postAnonymous("/api/v1/admin/auth/login", jsonLogin("it_lockme", "ItLock2026pwdX"));
        assertEquals(HttpStatus.UNAUTHORIZED, locked.getStatusCode());
        assertTrue(raw(locked.getBody()).contains("锁定"), raw(locked.getBody()));
    }

    @Test
    void 缺少CSRF头位的写操作被拒绝() {
        login(SUPER, PWD);
        ResponseEntity<String> blocked = postWithoutCsrf("/api/v1/admin/feedback/1/decision",
                "{\"decision\":\"ACCEPTED\",\"note\":\"缺少CSRF\"}");
        assertEquals(HttpStatus.FORBIDDEN, blocked.getStatusCode());
        assertTrue(raw(blocked.getBody()).contains("CSRF_TOKEN_INVALID"), raw(blocked.getBody()));
    }

    @Test
    void 数据审核员不能发布设施也不能管理账号() {
        login(REVIEWER, "ItReview2026pwd");
        assertEquals(HttpStatus.FORBIDDEN,
                post("/api/v1/admin/review/facilities/1/publish",
                        "{\"verificationNote\":\"越权尝试\",\"confirmedCurrent\":true}").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, get("/api/v1/admin/accounts").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, get("/api/v1/admin/data-sources").getStatusCode());
    }

    @Test
    void 发布审核员可以发布但不能建账号() {
        login(PUBLISHER, "ItPublish2026pwd");
        assertEquals(HttpStatus.FORBIDDEN, get("/api/v1/admin/accounts").getStatusCode());
        ResponseEntity<String> publish = post("/api/v1/admin/review/facilities/1/publish",
                "{\"verificationNote\":\"核实说明\",\"confirmedCurrent\":true}");
        // 关键点是权限校验已通过：返回的是业务校验或不存在的错误，而不是 403。
        assertTrue(publish.getStatusCode().is4xxClientError(), "应为4xx，实际" + publish.getStatusCode());
        assertTrue(publish.getStatusCode() != HttpStatus.FORBIDDEN, "发布审核员不应被权限拦截");
    }

    @Test
    void 初始口令未修改前禁止其他后台操作() {
        ensureAccount("it_firstlogin", "DATA_REVIEWER", "ItFirst2026pwd", true);
        login("it_firstlogin", "ItFirst2026pwd");
        assertEquals(HttpStatus.FORBIDDEN, get("/api/v1/admin/review/fragments").getStatusCode());
        assertTrue(raw(get("/api/v1/admin/review/fragments").getBody()).contains("PASSWORD_CHANGE_REQUIRED"));
        assertEquals(HttpStatus.OK, get("/api/v1/admin/auth/me").getStatusCode());
    }

    @Test
    void 登录成功失败和越权都写入审计日志() {
        login(SUPER, PWD);
        String superCsrf = csrf();
        login(REVIEWER, "ItReview2026pwd");
        assertEquals(HttpStatus.FORBIDDEN, get("/api/v1/admin/accounts").getStatusCode());
        clearSession();
        login(SUPER, PWD);
        ResponseEntity<String> logs = get("/api/v1/admin/audit-logs?page=0&size=100");
        assertEquals(HttpStatus.OK, logs.getStatusCode());
        String body = raw(logs.getBody());
        assertTrue(body.contains("ADMIN_LOGIN"), body);
        assertTrue(body.contains("ACCESS_DENIED") || body.contains("DENIED"), body);
        assertTrue(!body.contains("password_hash"), "审计输出不应包含口令散列字段");
    }

    @Test
    void 退出登录后会话立即失效() {
        login(SUPER, PWD);
        assertEquals(HttpStatus.OK, get("/api/v1/admin/auth/me").getStatusCode());
        assertEquals(HttpStatus.OK, post("/api/v1/admin/auth/logout", "{}").getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, get("/api/v1/admin/auth/me").getStatusCode());
    }
}
