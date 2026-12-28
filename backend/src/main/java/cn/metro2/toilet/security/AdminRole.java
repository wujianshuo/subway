package cn.metro2.toilet.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 后台角色。数据审核员只做分类，发布权在数据发布审核员手里，
 * 因此“审核员不能越权发布”由代码而不是约定保证。
 */
public enum AdminRole {
    SUPER_ADMIN("超级管理员", new AdminPermission[]{
        AdminPermission.ADMIN_USER_MANAGE, AdminPermission.AUDIT_LOG_READ, AdminPermission.DATA_SOURCE_MANAGE,
        AdminPermission.CANDIDATE_READ, AdminPermission.FRAGMENT_REVIEW, AdminPermission.FACILITY_CLASSIFY,
        AdminPermission.FACILITY_CHANGE_REQUEST, AdminPermission.FACILITY_PUBLISH, AdminPermission.FACILITY_CHANGE_APPROVE,
        AdminPermission.ROUTE_MANAGE, AdminPermission.MEDIA_UPLOAD, AdminPermission.MEDIA_PRIVACY_REVIEW,
        AdminPermission.FEEDBACK_REVIEW}),
    DATA_ADMIN("数据管理员", new AdminPermission[]{
        AdminPermission.DATA_SOURCE_MANAGE, AdminPermission.CANDIDATE_READ, AdminPermission.FRAGMENT_REVIEW,
        AdminPermission.FACILITY_CLASSIFY, AdminPermission.FACILITY_CHANGE_REQUEST, AdminPermission.ROUTE_MANAGE,
        AdminPermission.MEDIA_UPLOAD, AdminPermission.MEDIA_PRIVACY_REVIEW, AdminPermission.FEEDBACK_REVIEW}),
    DATA_REVIEWER("数据审核员", new AdminPermission[]{
        AdminPermission.CANDIDATE_READ, AdminPermission.FRAGMENT_REVIEW, AdminPermission.FACILITY_CLASSIFY,
        AdminPermission.FACILITY_CHANGE_REQUEST, AdminPermission.ROUTE_MANAGE, AdminPermission.MEDIA_UPLOAD,
        AdminPermission.FEEDBACK_REVIEW}),
    PUBLISH_REVIEWER("数据发布审核员", new AdminPermission[]{
        AdminPermission.CANDIDATE_READ, AdminPermission.FACILITY_PUBLISH, AdminPermission.FACILITY_CHANGE_APPROVE,
        AdminPermission.MEDIA_PRIVACY_REVIEW, AdminPermission.AUDIT_LOG_READ});

    private final String label;
    private final Set<AdminPermission> permissions;

    AdminRole(String label, AdminPermission[] permissions) {
        this.label = label;
        this.permissions = Collections.unmodifiableSet(
                new HashSet<AdminPermission>(Arrays.asList(permissions)));
    }

    public String getLabel() {
        return label;
    }

    public Set<AdminPermission> getPermissions() {
        return permissions;
    }

    public boolean allows(AdminPermission permission) {
        return permission != null && permissions.contains(permission);
    }

    /** 供后台界面展示角色职责，避免前端再抄一份权限表。 */
    public List<String> getPermissionLabels() {
        List<String> labels = new ArrayList<String>();
        for (AdminPermission permission : AdminPermission.values()) {
            if (permissions.contains(permission)) {
                labels.add(permission.getLabel());
            }
        }
        return labels;
    }

    public static AdminRole fromCode(String code) {
        if (code == null) {
            return null;
        }
        String trimmed = code.trim();
        for (AdminRole role : values()) {
            if (role.name().equalsIgnoreCase(trimmed)) {
                return role;
            }
        }
        return null;
    }
}
