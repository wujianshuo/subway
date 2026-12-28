package cn.metro2.toilet.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 角色权限矩阵。这里锁住“审核员不能越权发布”等边界，避免后续改代码时悄悄放开。 */
class AdminRoleTest {

    @Test
    void 数据审核员不能发布设施也不能管理账号() {
        assertFalse(AdminRole.DATA_REVIEWER.allows(AdminPermission.FACILITY_PUBLISH));
        assertFalse(AdminRole.DATA_REVIEWER.allows(AdminPermission.FACILITY_CHANGE_APPROVE));
        assertFalse(AdminRole.DATA_REVIEWER.allows(AdminPermission.ADMIN_USER_MANAGE));
        assertFalse(AdminRole.DATA_REVIEWER.allows(AdminPermission.DATA_SOURCE_MANAGE));
        assertTrue(AdminRole.DATA_REVIEWER.allows(AdminPermission.FRAGMENT_REVIEW));
        assertTrue(AdminRole.DATA_REVIEWER.allows(AdminPermission.FACILITY_CLASSIFY));
    }

    @Test
    void 数据管理员可以申请变更但不能批准发布() {
        assertTrue(AdminRole.DATA_ADMIN.allows(AdminPermission.FACILITY_CHANGE_REQUEST));
        assertFalse(AdminRole.DATA_ADMIN.allows(AdminPermission.FACILITY_CHANGE_APPROVE));
        assertFalse(AdminRole.DATA_ADMIN.allows(AdminPermission.FACILITY_PUBLISH));
        assertTrue(AdminRole.DATA_ADMIN.allows(AdminPermission.DATA_SOURCE_MANAGE));
        assertTrue(AdminRole.DATA_ADMIN.allows(AdminPermission.MEDIA_UPLOAD));
    }

    @Test
    void 发布审核员可以发布和审批但没有账号管理权() {
        assertTrue(AdminRole.PUBLISH_REVIEWER.allows(AdminPermission.FACILITY_PUBLISH));
        assertTrue(AdminRole.PUBLISH_REVIEWER.allows(AdminPermission.FACILITY_CHANGE_APPROVE));
        assertTrue(AdminRole.PUBLISH_REVIEWER.allows(AdminPermission.AUDIT_LOG_READ));
        assertFalse(AdminRole.PUBLISH_REVIEWER.allows(AdminPermission.ADMIN_USER_MANAGE));
        assertFalse(AdminRole.PUBLISH_REVIEWER.allows(AdminPermission.FRAGMENT_REVIEW));
    }

    @Test
    void 超级管理员覆盖全部权限() {
        for (AdminPermission permission : AdminPermission.values()) {
            assertTrue(AdminRole.SUPER_ADMIN.allows(permission), permission.name());
        }
    }

    @Test
    void 角色编码解析忽略大小写且拒绝未知值() {
        assertNotNull(AdminRole.fromCode(" data_reviewer "));
        assertTrue(AdminRole.DATA_ADMIN == AdminRole.fromCode("DATA_ADMIN"));
        assertNull(AdminRole.fromCode("ROOT"));
        assertNull(AdminRole.fromCode(null));
    }

    @Test
    void 登录主体身份包含角色便于审计追溯() {
        AdminPrincipal principal = new AdminPrincipal(1L, "zhangsan", "张三",
                AdminRole.DATA_REVIEWER, false, false, "session");
        assertTrue(principal.identity().startsWith("zhangsan("));
        assertTrue(principal.identity().contains("DATA_REVIEWER"));
        assertFalse(principal.allows(AdminPermission.FACILITY_PUBLISH));
    }
}
