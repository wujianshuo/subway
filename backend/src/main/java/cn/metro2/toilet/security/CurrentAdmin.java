package cn.metro2.toilet.security;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 过滤器写入的当前管理员上下文，服务层从这里取审核人身份，不接受请求体里的 reviewer。 */
public final class CurrentAdmin {
    public static final String REQUEST_ATTRIBUTE = "cn.metro2.toilet.currentAdmin";
    private static final ThreadLocal<AdminPrincipal> HOLDER = new ThreadLocal<AdminPrincipal>();

    private CurrentAdmin() {
    }

    static void set(AdminPrincipal principal) {
        HOLDER.set(principal);
    }

    static void clear() {
        HOLDER.remove();
    }

    public static AdminPrincipal get() {
        return HOLDER.get();
    }

    public static AdminPrincipal require() {
        AdminPrincipal principal = HOLDER.get();
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录管理后台");
        }
        return principal;
    }

    /** 业务接口需要操作人姓名时的取值入口；未登录场景（如公开提交）返回 null。 */
    public static String actorName() {
        AdminPrincipal principal = HOLDER.get();
        return principal == null ? null : principal.identity();
    }
}
