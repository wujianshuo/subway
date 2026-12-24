package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.security.AdminPrincipal;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.FacilityChangeService;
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
 * 设施管理与变更审批。申请和审批分开：
 * 数据管理员提交变更申请，数据发布审核员决定是否生效。
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminFacilityController {
    private final FacilityChangeService changeService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminFacilityController(FacilityChangeService changeService, AdminAccessGuard guard,
                                   AdminAuditService auditService) {
        this.changeService = changeService;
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
