package cn.metro2.toilet.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 口令强度校验。最低 6 位，纯数字可接受；默认口令黑名单仍拦截。 */
public final class PasswordPolicy {
    private static final int MIN_LENGTH = 6;
    private static final int MAX_LENGTH = 64;
    private static final String[] DENY_PREFIX = {
            "change_me", "changeme", "password", "passwd", "welcome", "metro2toilet",
            "metro2admin", "test123", "abc123456789", "qwer1234"};
    private static final Set<String> DENY = new HashSet<String>(Arrays.asList(
            "123456", "12345678", "111111", "000000", "666666", "888888",
            "password", "admin", "root"));

    private PasswordPolicy() {
    }

    public static List<String> check(String username, String password) {
        List<String> problems = new ArrayList<String>();
        if (password == null || password.trim().isEmpty()) {
            problems.add("口令不能为空");
            return problems;
        }
        if (password.length() < MIN_LENGTH) {
            problems.add("口令长度不足" + MIN_LENGTH + "位");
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
        return problems;
    }

    public static String describe() {
        return "口令要求：至少" + MIN_LENGTH + "位";
    }
}
