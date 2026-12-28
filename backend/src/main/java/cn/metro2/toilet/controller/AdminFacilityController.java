package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.FacilityChangeService;
import cn.metro2.toilet.service.FacilityTagService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设施管理与变更审批。申请和审批分开：
 * 数据管理员提交变更申请，数据发布审核员决定是否生效。
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminFacilityController {
    private final FacilityChangeService changeService;
    private final FacilityTagService tagService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminFacilityController(FacilityChangeService changeService, FacilityTagService tagService,
                                   AdminAccessGuard guard, AdminAuditService auditService) {
        this.changeService = changeService;
        this.tagService = tagService;
        this.guard = guard;
        this.auditService = auditService;
    }

    public static class ChangeRequest {
        private String changeType;
        private Map<String, Object> proposal;
        private String reason;
        public ChangeRequest() { }
        public String getChangeType() { return changeType; }
        public void setChangeType(String changeType) { this.changeType = changeType; }
        public Map<String, Object> getProposal() { return proposal; }
        public void setProposal(Map<String, Object> proposal) { this.proposal = proposal; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }

    public static class TagRequest {
        private List<String> tags;
        private String note;
        public TagRequest() { }
        public List<String> getTags() { return tags; }
        public void setTags(List<String> tags) { this.tags = tags; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    public static class ApprovalRequest {
        private String note;
        public ApprovalRequest() { }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    @GetMapping("/facilities")
    public Map<String, Object> list(@RequestParam(required = false) String status,
                                    @RequestParam(required = false) Long stationId,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "30") int size) {
        guard.require(AdminPermission.CANDIDATE_READ);
        return changeService.listFacilities(status, stationId, page, size);
    }

    @GetMapping("/facilities/{facilityId}")
    public Map<String, Object> detail(@PathVariable long facilityId) {
        guard.require(AdminPermission.CANDIDATE_READ);
        return changeService.facilityDetail(facilityId);
    }

    /** 标签字典与当前标签，供后台编辑使用。 */
    @GetMapping("/facilities/{facilityId}/tags")
    public Map<String, Object> tags(@PathVariable long facilityId) {
        guard.require(AdminPermission.CANDIDATE_READ);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("allowed", tagService.dictionary());
        body.put("manual", tagService.manualTags(facilityId));
        return body;
    }

    /**
     * 整组替换人工标签。标签直接决定乘客端男厕、女厕、母婴室筛选结果，
     * 因此按发布权限控制，并写入操作日志。
     */
    @PutMapping("/facilities/{facilityId}/tags")
    public Map<String, Object> replaceTags(@PathVariable long facilityId, @RequestBody TagRequest request) {
        AdminPrincipal principal = guard.require(AdminPermission.FACILITY_PUBLISH);
        List<String> saved = tagService.replaceManualTags(facilityId, request.getTags(),
                request.getNote(), principal.getUsername());
        auditService.record("FACILITY_TAGS_REPLACE", "METRO_FACILITY", facilityId, "SUCCESS",
                "操作人=" + principal.getUsername() + "，标签=" + saved + "，依据=" + request.getNote());
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("facilityId", Long.valueOf(facilityId));
        body.put("manual", saved);
        body.put("message", "标签已更新，乘客端按新标签筛选");
        return body;
    }

    @PostMapping("/facilities/{facilityId}/change-requests")
    public Map<String, Object> createChange(@PathVariable long facilityId, @RequestBody ChangeRequest request) {
        guard.require(AdminPermission.FACILITY_CHANGE_REQUEST);
        Map<String, Object> result = changeService.createChangeRequest(facilityId, request.getChangeType(),
                request.getProposal(), request.getReason());
        auditService.record("FACILITY_CHANGE_REQUEST", "METRO_FACILITY", facilityId, "SUCCESS",
                "类型=" + result.get("changeType") + "，变更项=" + ((List<?>) result.get("diff")).size());
        return result;
    }

    @GetMapping("/facility-changes")
    public Map<String, Object> listChanges(@RequestParam(defaultValue = "PENDING") String status,
                                           @RequestParam(required = false) Long stationId,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "30") int size) {
        guard.require(AdminPermission.CANDIDATE_READ);
        return changeService.listChanges(status, stationId, page, size);
    }

    @GetMapping("/facility-changes/{changeId}")
    public Map<String, Object> changeDetail(@PathVariable long changeId) {
        guard.require(AdminPermission.CANDIDATE_READ);
        return changeService.changeDetail(changeId);
    }

    @PostMapping("/facility-changes/{changeId}/approve")
    public Map<String, Object> approve(@PathVariable long changeId, @RequestBody ApprovalRequest request) {
        AdminPrincipal principal = guard.require(AdminPermission.FACILITY_CHANGE_APPROVE);
        Map<String, Object> result = changeService.approveChange(changeId, request.getNote());
        auditService.record("FACILITY_CHANGE_APPROVE", "FACILITY_CHANGE", changeId, "SUCCESS",
                "审批人=" + principal.getUsername() + "，变更项=" + ((List<?>) result.get("diff")).size());
        return result;
    }

    @PostMapping("/facility-changes/{changeId}/reject")
    public Map<String, Object> reject(@PathVariable long changeId, @RequestBody ApprovalRequest request) {
        AdminPrincipal principal = guard.require(AdminPermission.FACILITY_CHANGE_APPROVE);
        Map<String, Object> result = changeService.rejectChange(changeId, request.getNote());
        auditService.record("FACILITY_CHANGE_REJECT", "FACILITY_CHANGE", changeId, "SUCCESS",
                "驳回人=" + principal.getUsername() + "，原因=" + request.getNote());
        return result;
    }
}
