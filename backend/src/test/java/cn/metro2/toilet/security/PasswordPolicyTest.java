package cn.metro2.toilet.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTest {

    @Test
    void 拒绝过短口令() {
        assertFalse(PasswordPolicy.check("admin", "Ab1").isEmpty());
    }

    @Test
    void 拒绝纯字母和纯数字() {
        assertFalse(PasswordPolicy.check("admin", "abcdefghijklmn").isEmpty());
        assertFalse(PasswordPolicy.check("admin", "1234567890123").isEmpty());
    }

    @Test
    void 拒绝包含登录名() {
        assertFalse(PasswordPolicy.check("zhangsan", "zhangsan2026abc").isEmpty());
    }

    @Test
    void 拒绝常见默认口令() {
        assertFalse(PasswordPolicy.check("ops", "ChangeMe2026abcd").isEmpty());
        assertFalse(PasswordPolicy.check("ops", "Metro2Toilet2026").isEmpty());
    }

    @Test
    void 接受符合要求的口令() {
        assertTrue(PasswordPolicy.check("ops", "Gzmetro#2026field").isEmpty(),
                () -> "实际返回: " + PasswordPolicy.check("ops", "Gzmetro#2026field"));
    }

    @Test
    void 空口令直接拒绝并给出说明() {
        assertEquals(1, PasswordPolicy.check("ops", "   ").size());
        assertTrue(PasswordPolicy.describe().contains("12"));
    }
}
