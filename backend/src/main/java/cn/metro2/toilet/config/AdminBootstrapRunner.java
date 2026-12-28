package cn.metro2.toilet.config;

import cn.metro2.toilet.security.AdminRole;
import cn.metro2.toilet.security.PasswordPolicy;
import cn.metro2.toilet.service.AdminAccountService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 首个超级管理员初始化。只有系统里还没有任何账号时才生效，
 * 口令来自环境变量，不接受默认口令，也不会在已有账号时重复创建。
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdminAccountService accountService;

    @Value("${app.admin.bootstrap-username:}")
    private String bootstrapUsername;
    @Value("${app.admin.bootstrap-password:}")
    private String bootstrapPassword;
    @Value("${app.admin.bootstrap-display-name:系统管理员}")
    private String bootstrapDisplayName;

    public AdminBootstrapRunner(AdminAccountService accountService) {
        this.accountService = accountService;
    }

    @Override
    public void run(ApplicationArguments args) {
        int existing = accountService.countAccounts();
        if (existing > 0) {
            return;
        }
        if (isBlank(bootstrapUsername) || isBlank(bootstrapPassword)) {
            log.warn("系统中还没有任何管理员账号，后台管理接口暂不可用。请设置环境变量 "
                    + "ADMIN_BOOTSTRAP_USERNAME 和 ADMIN_BOOTSTRAP_PASSWORD（{}）后重启。",
                    PasswordPolicy.describe(accountService.passwordMode()));
            return;
        }
        List<String> problems = PasswordPolicy.check(bootstrapUsername, bootstrapPassword, accountService.passwordMode());
        if (!problems.isEmpty()) {
            log.error("初始管理员口令不符合要求，未创建账号：{}", String.valueOf(problems));
            return;
        }
        accountService.createAccount(bootstrapUsername, bootstrapDisplayName, AdminRole.SUPER_ADMIN.name(),
                bootstrapPassword, true);
        log.info("已创建初始超级管理员 {}，首次登录后必须修改口令。", bootstrapUsername);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
