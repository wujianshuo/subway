package cn.metro2.toilet.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 口令强度校验。口令只用于生成散列，不写库、不写日志。 */
public final class PasswordPolicy {
    private static final int MIN_LENGTH = 12;
    private static final int MAX_LENGTH = 64;
    /** 默认口令和示例口令前缀。命中即拒绝，防止把部署文档里的示例口令直接带到生产环境。 */
    private static final String[] DENY_PREFIX = {
            "change_me", "changeme", "password", "passwd", "admin", "welcome", "metro2toilet",
            "metro2admin", "test123", "123456789012", "abc123456789", "qwer1234" };
    private static final Set<String> DENY = new HashSet<String>(Arrays.asList(
            "123456789012", "abc123456789", "password123", "adminadmin"));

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
        boolean hasLetter = false;
        boolean hasDigit = false;
        boolean hasSymbol = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (!Character.isWhitespace(c)) {
                hasSymbol = true;
            }
        }
        if (!hasLetter || !hasDigit) {
            problems.add("口令必须同时包含字母和数字");
        }
        if (!hasLetter && !hasDigit && !hasSymbol) {
            problems.add("口令包含无法识别的字符");
        }
        if (password.trim().contains(" ")) {
            problems.add("口令首尾不能有空格");
        }
        if (username != null && !username.trim().isEmpty()
                && password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT))) {
            problems.add("口令不能包含登录名");
        }
        String lowerCase = password.toLowerCase(Locale.ROOT);
        if (DENY.contains(lowerCase) || startsWithDenied(lowerCase)) {
            problems.add("口令过于简单或使用了部署文档中的示例口令");
        }
        return problems;
    }

    private static boolean startsWithDenied(String lowerCase) {
        for (String prefix : DENY_PREFIX) {
            if (lowerCase.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static String describe() {
        return "口令要求：至少" + MIN_LENGTH + "位，同时包含字母和数字，不能使用默认口令或登录名";
    }
}
