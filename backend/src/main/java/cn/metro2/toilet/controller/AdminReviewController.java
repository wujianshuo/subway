package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.AdminReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 原始资料人工审核接口。全部要求已登录会话和对应权限；
 * 审核人以登录身份为准，请求体里的 reviewer 字段仅为兼容旧客户端保留，服务端不使用。
 */
@RestController
@RequestMapping("/api/v1/admin/review")
public class AdminReviewController {
    private final AdminReviewService adminReviewService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminReviewController(AdminReviewService adminReviewService, AdminAccessGuard guard,
                                 AdminAuditService auditService) {
        this.adminReviewService = adminReviewService;
        this.guard = guard;
        this.auditService = auditService;
    }

    @GetMapping("/fragments")
    public Map<String, Object> listFragments(
            @RequestParam(defaultValue = "PENDING_REVIEW") String status,
            @RequestParam(required = false) Long stationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        guard.require(AdminPermission.FRAGMENT_REVIEW);
        return adminReviewService.listFragments(status, stationId, page, size);
    }

    @PostMapping("/fragments/{fragmentId}/decision")
    public Map<String, Object> decideFragment(@PathVariable long fragmentId,
                                             @RequestBody ReviewDecisionRequest request) {
        AdminPrincipal principal = guard.require(AdminPermission.FRAGMENT_REVIEW);
        Map<String, Object> result = adminReviewService.decideFragment(fragmentId, request);
        auditService.record("FRAGMENT_DECISION", "CRAWL_RAW_FRAGMENT", fragmentId, "SUCCESS",
                "动作=" + request.getAction() + "，结果=" + result.get("reviewStatus") + "，操作人=" + principal.getUsername());
        return result;
    }

    @PostMapping("/fragments/{fragmentId}/split")
    public Map<String, Object> splitFragment(@PathVariable long fragmentId,
                                            @RequestBody SplitFragmentRequest request) {
        guard.require(AdminPermission.FRAGMENT_REVIEW);
        Map<String, Object> result = adminReviewService.splitFragment(fragmentId, request);
        auditService.record("FRAGMENT_SPLIT", "CRAWL_RAW_FRAGMENT", fragmentId, "SUCCESS",
                "新增子片段=" + result.get("createdChildren"));
        return result;
    }

    @GetMapping("/facilities")
    public List<Map<String, Object>> listDraftFacilities() {
        guard.require(AdminPermission.CANDIDATE_READ);
        return adminReviewService.listDraftFacilities();
    }

    @PostMapping("/facilities/{facilityId}/publish")
    public Map<String, Object> publishFacility(@PathVariable long facilityId,
                                              @RequestBody PublishFacilityRequest request) {
        AdminPrincipal principal = guard.require(AdminPermission.FACILITY_PUBLISH);
        try {
            Map<String, Object> result = adminReviewService.publishFacility(facilityId, request);
            auditService.record("FACILITY_PUBLISH", "METRO_FACILITY", facilityId, "SUCCESS",
                    "发布人=" + principal.getUsername());
            return result;
        } catch (RuntimeException exception) {
            auditService.record("FACILITY_PUBLISH", "METRO_FACILITY", facilityId, "FAILED",
                    "发布失败：" + exception.getMessage());
            throw exception;
        }
    }

    /** Java 8 兼容请求体。reviewer 字段已废弃，服务端使用登录身份。 */
    public static class ReviewDecisionRequest {
        private String action;
        private String facilityType;
        private String facilityName;
        private String locationDesc;
        private String reviewer;
        private String note;
        public ReviewDecisionRequest() {}
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public String getFacilityType() { return facilityType; }
        public void setFacilityType(String facilityType) { this.facilityType = facilityType; }
        public String getFacilityName() { return facilityName; }
        public void setFacilityName(String facilityName) { this.facilityName = facilityName; }
        public String getLocationDesc() { return locationDesc; }
        public void setLocationDesc(String locationDesc) { this.locationDesc = locationDesc; }
        public String getReviewer() { return reviewer; }
        public void setReviewer(String reviewer) { this.reviewer = reviewer; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    public static class SplitFragmentRequest {
        private List<String> parts;
        private String reviewer;
        private String note;
        public SplitFragmentRequest() {}
        public List<String> getParts() { return parts; }
        public void setParts(List<String> parts) { this.parts = parts; }
        public String getReviewer() { return reviewer; }
        public void setReviewer(String reviewer) { this.reviewer = reviewer; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    public static class PublishFacilityRequest {
        private String reviewer;
        private String verificationNote;
        private Boolean confirmedCurrent;
        public PublishFacilityRequest() {}
        public String getReviewer() { return reviewer; }
        public void setReviewer(String reviewer) { this.reviewer = reviewer; }
        public String getVerificationNote() { return verificationNote; }
        public void setVerificationNote(String verificationNote) { this.verificationNote = verificationNote; }
        public Boolean getConfirmedCurrent() { return confirmedCurrent; }
        public void setConfirmedCurrent(Boolean confirmedCurrent) { this.confirmedCurrent = confirmedCurrent; }
    }
}
