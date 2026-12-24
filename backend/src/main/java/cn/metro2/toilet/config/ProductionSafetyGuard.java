package cn.metro2.toilet.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 生产环境启动自检。发现默认口令、空密钥、明文 Cookie 等风险时直接拒绝启动，
 * 避免带着开发期配置对外提供服务。
 */
@Component
public class ProductionSafetyGuard {
    private static final Logger log = LoggerFactory.getLogger(ProductionSafetyGuard.class);

    @Value("${app.environment:dev}")
    private String environment;
    @Value("${app.admin.cookie-secure:false}")
    private boolean cookieSecure;
    @Value("${app.legacy-admin-token.enabled:false}")
    private boolean legacyTokenEnabled;
    @Value("${spring.datasource.password:}")
    private String datasourcePassword;
    @Value("${app.rate-limit.enabled:true}")
    private boolean rateLimitEnabled;

    private final List<String> problems = new ArrayList<String>();

    @EventListener(ApplicationReadyEvent.class)
    public void verify() {
        if (!"prod".equalsIgnoreCase(environment)) {
            if (!cookieSecure) {
                log.warn("当前为 {} 环境，会话 Cookie 未启用 Secure；对外发布前必须设置 ADMIN_COOKIE_SECURE=true。", environment);
            }
            return;
        }
        check(cookieSecure, "生产环境必须启用 HTTPS 与安全 Cookie（ADMIN_COOKIE_SECURE=true）");
        check(!legacyTokenEnabled, "生产环境不得启用开发期 ADMIN_API_TOKEN 入口");
        check(!isDefault(datasourcePassword), "生产环境数据库口令不能使用默认值 change_me_app_password");
        check(rateLimitEnabled, "生产环境必须启用接口频率限制");
        if (!problems.isEmpty()) {
            for (String problem : problems) {
                log.error("生产环境配置检查未通过：{}", problem);
            }
            throw new IllegalStateException("生产环境配置检查未通过，共 " + problems.size()
                    + " 项，详见日志。请修正后重启。");
        }
        log.info("生产环境配置检查通过。");
    }

    private void check(boolean conditionPassed, String message) {
        if (!conditionPassed) {
            problems.add(message);
        }
    }

    private static boolean isDefault(String value) {
        if (value == null || value.trim().isEmpty()) {
            return true;
        }
        String lower = value.trim().toLowerCase();
        return lower.startsWith("change_me") || lower.equals("root") || lower.equals("password") || lower.equals("123456");
    }
}
