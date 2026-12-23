package cn.metro2.toilet.controller;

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

@RestController
@RequestMapping("/api/v1/admin/review")
public class AdminReviewController {
    private final AdminReviewService adminReviewService;

    public AdminReviewController(AdminReviewService adminReviewService) {
        this.adminReviewService = adminReviewService;
    }

    @GetMapping("/fragments")
    public Map<String, Object> listFragments(
            @RequestParam(defaultValue = "PENDING_REVIEW") String status,
            @RequestParam(required = false) Long stationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        return adminReviewService.listFragments(status, stationId, page, size);
    }

    @PostMapping("/fragments/{fragmentId}/decision")
    public Map<String, Object> decideFragment(@PathVariable long fragmentId,
                                               @RequestBody ReviewDecisionRequest request) {
        return adminReviewService.decideFragment(fragmentId, request);
    }

    @PostMapping("/fragments/{fragmentId}/split")
    public Map<String, Object> splitFragment(@PathVariable long fragmentId,
                                              @RequestBody SplitFragmentRequest request) {
        return adminReviewService.splitFragment(fragmentId, request);
    }

    @GetMapping("/facilities")
    public List<Map<String, Object>> listDraftFacilities() {
        return adminReviewService.listDraftFacilities();
    }

    @PostMapping("/facilities/{facilityId}/publish")
    public Map<String, Object> publishFacility(@PathVariable long facilityId,
                                                @RequestBody PublishFacilityRequest request) {
        return adminReviewService.publishFacility(facilityId, request);
    }

    /** Java 8 compatible request DTO. */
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
