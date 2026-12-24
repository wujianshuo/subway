package cn.metro2.toilet.service;

import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.security.CurrentAdmin;
import cn.metro2.toilet.security.RequestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员操作日志。后台写操作都会调用它，保证发布和修改可追溯。
 * 记录内容不包含口令、令牌和完整 Cookie。
 */
@Service
public class AdminAuditService {
    private static final Logger log = LoggerFactory.getLogger(AdminAuditService.class);
    private static final int DETAIL_LIMIT = 2000;

    private final JdbcTemplate jdbcTemplate;

    public AdminAuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(String action, String targetType, Object targetId, String result, String detail) {
        insert(CurrentAdmin.get(), action, targetType, targetId, result, detail);
    }

    /** 登录成功和失败都要留痕，此时还没有已认证身份，用户名取登录输入。 */
    public void recordLogin(String attemptedUsername, String action, String result, String detail) {
        AdminPrincipal principal = CurrentAdmin.get();
        insert(principal, action, "ADMIN_USER", attemptedUsername, result, detail);
    }

    private void insert(AdminPrincipal principal, String action, String targetType, Object targetId,
                        String result, String detail) {
        HttpServletRequest request = currentRequest();
        String username = principal == null ? safeName(targetId) : principal.getUsername();
        String roleCode = principal == null || principal.getRole() == null ? null : principal.getRole().name();
        Long userId = principal == null ? null : principal.getUserId();
        jdbcTemplate.update(
                "INSERT INTO admin_audit_log (user_id, username, role_code, action, target_type, target_id, "
                        + "detail, client_ip, user_agent, result) VALUES (?,?,?,?,?,?,?,?,?,?)",
                userId, truncate(username, 64), roleCode, truncate(action, 60), targetType,
                targetId == null ? null : truncate(String.valueOf(targetId), 64),
                truncate(detail, DETAIL_LIMIT),
                request == null ? null : truncate(RequestUtils.clientIp(request), 64),
                request == null ? null : truncate(RequestUtils.userAgent(request), 300),
                result == null ? "SUCCESS" : result);
        if (log.isDebugEnabled()) {
            log.debug("后台操作 action={} operator={} target={}/{} result={}", action, username, targetType, targetId, result);
        }
    }

    public Map<String, Object> query(String username, String action, String from, String to, int page, int size) {
        StringBuilder conditions = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<Object>();
        if (!isBlank(username)) {
            conditions.append(" AND username LIKE ? ");
            args.add("%" + username.trim() + "%");
        }
        if (!isBlank(action)) {
            conditions.append(" AND action = ? ");
            args.add(action.trim());
        }
        if (!isBlank(from)) {
            conditions.append(" AND created_at >= ? ");
            args.add(from.trim() + " 00:00:00");
        }
        if (!isBlank(to)) {
            conditions.append(" AND created_at <= ? ");
            args.add(to.trim() + " 23:59:59");
        }
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_audit_log" + conditions, Integer.class, args.toArray());
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String sql = "SELECT id, username, role_code AS roleCode, action, target_type AS targetType, "
                + "target_id AS targetId, detail, client_ip AS clientIp, result, created_at AS createdAt "
                + "FROM admin_audit_log" + conditions + " ORDER BY id DESC LIMIT ? OFFSET ?";
        args.add(safeSize);
        args.add(safePage * safeSize);
        List<Map<String, Object>> items = jdbcTemplate.queryForList(sql, args.toArray());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    private static String safeName(Object targetId) {
        return targetId == null || String.valueOf(targetId).trim().isEmpty() ? "anonymous" : String.valueOf(targetId);
    }

    private static HttpServletRequest currentRequest() {
        Object attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes) {
            return ((ServletRequestAttributes) attributes).getRequest();
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String truncate(String value, int limit) {
        if (value == null) {
            return null;
        }
        return value.length() <= limit ? value : value.substring(0, limit);
    }
}
