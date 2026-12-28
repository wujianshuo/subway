package cn.metro2.toilet.security;

/** 后台操作权限。权限只在这里定义，接口层按权限判断，避免散落的角色名比较。 */
public enum AdminPermission {
    ADMIN_USER_MANAGE("管理员账号管理"),
    AUDIT_LOG_READ("操作日志查询"),
    DATA_SOURCE_MANAGE("数据来源与许可管理"),
    CANDIDATE_READ("候选资料查阅"),
    FRAGMENT_REVIEW("原始资料片段审核"),
    FACILITY_CLASSIFY("设施草稿建档"),
    FACILITY_CHANGE_REQUEST("设施变更申请"),
    FACILITY_PUBLISH("设施正式发布"),
    FACILITY_CHANGE_APPROVE("设施变更审批"),
    ROUTE_MANAGE("站内路线维护"),
    MEDIA_UPLOAD("照片上传"),
    MEDIA_PRIVACY_REVIEW("照片隐私审核"),
    FEEDBACK_REVIEW("乘客纠错处理");

    private final String label;

    AdminPermission(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
