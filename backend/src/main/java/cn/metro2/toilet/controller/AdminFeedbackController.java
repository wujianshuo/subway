package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.FeedbackService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 后台纠错审核队列。 */
@RestController
@RequestMapping("/api/v1/admin/feedback")
public class AdminFeedbackController {
    private final FeedbackService feedbackService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminFeedbackController(FeedbackService feedbackService, AdminAccessGuard guard,
                                   AdminAuditService auditService) {
        this.feedbackService = feedbackService;
        this.guard = guard;
        this.auditService = auditService;
    }

    public static class DecisionRequest {
        private String decision;
        private String note;
        public DecisionRequest() { }
        public String getDecision() { return decision; }
        public void setDecision(String decision) { this.decision = decision; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(defaultValue = "PENDING") String status,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "30") int size) {
        guard.require(AdminPermission.FEEDBACK_REVIEW);
        return feedbackService.list(status, page, size);
    }

    @PostMapping("/{feedbackId}/decision")
    public Map<String, Object> decide(@PathVariable long feedbackId, @RequestBody DecisionRequest request) {
        guard.require(AdminPermission.FEEDBACK_REVIEW);
        Map<String, Object> result = feedbackService.decide(feedbackId, request.getDecision(), request.getNote());
        auditService.record("FEEDBACK_DECISION", "USER_FEEDBACK", feedbackId, "SUCCESS",
                "结论=" + result.get("reviewStatus") + "，说明=" + request.getNote());
        return result;
    }
}
