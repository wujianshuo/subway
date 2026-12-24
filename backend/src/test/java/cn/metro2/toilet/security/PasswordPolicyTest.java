package cn.metro2.toilet.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTest {

    @Test
    void rejectShortPassword() {
        assertFalse(PasswordPolicy.check("admin", "Ab1").isEmpty());
    }

    @Test
    void acceptSixDigitNumeric() {
        assertTrue(PasswordPolicy.check("admin", "957823").isEmpty(),
                () -> "actual: " + PasswordPolicy.check("admin", "957823"));
    }

    @Test
    void acceptLongMixed() {
        assertTrue(PasswordPolicy.check("ops", "Gzmetro2026field").isEmpty());
    }

    @Test
    void rejectCommonNumericPasswords() {
        assertFalse(PasswordPolicy.check("admin", "123456").isEmpty());
        assertFalse(PasswordPolicy.check("admin", "111111").isEmpty());
    }

    @Test
    void rejectDefaultPrefixes() {
        assertFalse(PasswordPolicy.check("ops", "change_me_2026").isEmpty());
        assertFalse(PasswordPolicy.check("ops", "password123").isEmpty());
    }

    @Test
    void blankPasswordRejected() {
        assertEquals(1, PasswordPolicy.check("ops", "   ").size());
        assertTrue(PasswordPolicy.describe().contains("6"));
    }
}
