package cn.metro2.toilet.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 口令强度校验。分两档：
 *
 * <p>STRICT（默认）：至少 10 位，必须同时含字母和数字，不允许纯数字，不允许包含登录名。
 * 正式对外运营用这一档。
 *
 * <p>RELAXED：至少 6 位，字符组成不限。只给内网试点或手机现场录入这种临时场景，
 * 需要显式配置 app.admin.password-policy=relaxed 才会启用。
 *
 * <p>两档都仍然拦截默认口令、示例口令前缀和常见弱口令。
 */
public final class PasswordPolicy {
    /** 严格档最小长度。 */
    private static final int STRICT_MIN_LENGTH = 10;
    /** 宽松档最小长度。 */
    private static final int RELAXED_MIN_LENGTH = 6;
    private static final int MAX_LENGTH = 64;

    private static final String[] DENY_PREFIX = {
            "change_me", "changeme", "password", "passwd", "welcome", "metro2toilet",
            "metro2admin", "test123", "abc123456789", "qwer1234"};

    private static final Set<String> DENY = new HashSet<String>(Arrays.asList(
            "123456", "12345678", "111111", "000000", "666666", "888888",
            "1234567890", "qwertyui", "aaaaaaaa",
            "password", "admin", "root"));

    private PasswordPolicy() {
    }

    /** 口令策略档位。 */
    public enum Mode {
        STRICT, RELAXED;

        /** 未识别的取值一律按 STRICT 处理，避免配置写错反而放宽。 */
        public static Mode from(String raw) {
            if (raw == null) {
                return STRICT;
            }
            String text = raw.trim().toLowerCase(Locale.ROOT);
            if ("relaxed".equals(text) || "loose".equals(text) || "basic".equals(text)) {
                return RELAXED;
            }
            return STRICT;
        }
    }

    public static List<String> check(String username, String password) {
        return check(username, password, Mode.STRICT);
    }

    public static List<String> check(String username, String password, Mode mode) {
        List<String> problems = new ArrayList<String>();
        Mode effective = mode == null ? Mode.STRICT : mode;
        int min = effective == Mode.STRICT ? STRICT_MIN_LENGTH : RELAXED_MIN_LENGTH;
        if (password == null || password.trim().isEmpty()) {
            problems.add("口令不能为空");
            return problems;
        }
        if (password.length() < min) {
            problems.add("口令长度不足" + min + "位");
        }
        if (password.length() > MAX_LENGTH) {
            problems.add("口令长度超过" + MAX_LENGTH + "位");
        }
        String lowerCase = password.toLowerCase(Locale.ROOT);
        if (DENY.contains(lowerCase)) {
            problems.add("口令过于简单，请换一个");
        }
        for (String prefix : DENY_PREFIX) {
            if (lowerCase.startsWith(prefix)) {
                problems.add("口令不能使用默认或示例口令前缀");
                break;
            }
        }
        if (effective == Mode.STRICT) {
            boolean hasLetter = false;
            boolean hasDigit = false;
            for (int i = 0; i < password.length(); i++) {
                char c = password.charAt(i);
                if (Character.isLetter(c)) {
                    hasLetter = true;
                } else if (Character.isDigit(c)) {
                    hasDigit = true;
                }
            }
            if (!hasLetter || !hasDigit) {
                problems.add("口令必须同时包含字母和数字");
            }
            if (username != null && username.trim().length() >= 3
                    && lowerCase.contains(username.trim().toLowerCase(Locale.ROOT))) {
                problems.add("口令不能包含登录名");
            }
        }
        return problems;
    }

    public static String describe() {
        return describe(Mode.STRICT);
    }

    public static String describe(Mode mode) {
        if (mode == Mode.RELAXED) {
            return "口令要求：至少" + RELAXED_MIN_LENGTH + "位（当前为宽松档，正式运营请改回 strict）";
        }
        return "口令要求：至少" + STRICT_MIN_LENGTH + "位，同时包含字母和数字";
    }
}
