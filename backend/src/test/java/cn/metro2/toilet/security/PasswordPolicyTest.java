package cn.metro2.toilet.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 口令策略两档行为。默认 strict，宽松档必须显式配置，且写错取值也按 strict 处理，
 * 避免配置拼错反而把口令要求放宽。
 */
class PasswordPolicyTest {

    @Test
    void 严格档拒绝过短口令() {
        assertFalse(PasswordPolicy.check("admin", "Ab1").isEmpty());
    }

    @Test
    void 严格档拒绝六位纯数字() {
        assertFalse(PasswordPolicy.check("admin", "957823").isEmpty(),
                "六位纯数字在 strict 档必须被拒绝");
    }

    @Test
    void 严格档要求字母与数字同时存在() {
        assertFalse(PasswordPolicy.check("ops", "abcdefghij").isEmpty(), "缺数字应拒绝");
        assertFalse(PasswordPolicy.check("ops", "1234567890").isEmpty(), "缺字母应拒绝");
        assertTrue(PasswordPolicy.check("ops", "Gz2026metro").isEmpty());
    }

    @Test
    void 严格档拒绝口令包含登录名() {
        assertFalse(PasswordPolicy.check("metroops", "Metroops2026").isEmpty());
        assertTrue(PasswordPolicy.check("op", "Metroops2026").isEmpty(),
                "登录名短于3位时不做包含判断");
    }

    @Test
    void 宽松档保留六位数字但拦截常见弱口令() {
        assertTrue(PasswordPolicy.check("admin", "957823", PasswordPolicy.Mode.RELAXED).isEmpty());
        assertFalse(PasswordPolicy.check("admin", "123456", PasswordPolicy.Mode.RELAXED).isEmpty());
        assertFalse(PasswordPolicy.check("admin", "111111", PasswordPolicy.Mode.RELAXED).isEmpty());
    }

    @Test
    void 两档都拦截默认口令前缀() {
        assertFalse(PasswordPolicy.check("ops", "change_me_2026").isEmpty());
        assertFalse(PasswordPolicy.check("ops", "password123").isEmpty());
        assertFalse(PasswordPolicy.check("ops", "change_me_2026", PasswordPolicy.Mode.RELAXED).isEmpty());
    }

    @Test
    void 档位取值无法识别时按严格档() {
        assertEquals(PasswordPolicy.Mode.STRICT, PasswordPolicy.Mode.from(null));
        assertEquals(PasswordPolicy.Mode.STRICT, PasswordPolicy.Mode.from(""));
        assertEquals(PasswordPolicy.Mode.STRICT, PasswordPolicy.Mode.from("strcit"));
        assertEquals(PasswordPolicy.Mode.RELAXED, PasswordPolicy.Mode.from("RELAXED"));
    }

    @Test
    void 空口令只报一条且说明文字随档位变化() {
        assertEquals(1, PasswordPolicy.check("ops", "   ").size());
        assertTrue(PasswordPolicy.describe().contains("10"));
        assertTrue(PasswordPolicy.describe(PasswordPolicy.Mode.RELAXED).contains("宽松"));
    }
}
