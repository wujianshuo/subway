package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 照片上传与隐私审核。 */
@RestController
@RequestMapping("/api/v1/admin/media")
public class AdminMediaController {
    private final MediaService mediaService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminMediaController(MediaService mediaService, AdminAccessGuard guard, AdminAuditService auditService) {
        this.mediaService = mediaService;
        this.guard = guard;
        this.auditService = auditService;
    }

    public static class PrivacyRequest {
        private String decision;
        private String note;
        public PrivacyRequest() { }
        public String getDecision() { return decision; }
        public void setDecision(String decision) { this.decision = decision; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    @PostMapping
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file,
                                      @RequestParam(required = false) Long stationId,
                                      @RequestParam(required = false) Long facilityId,
                                      @RequestParam(required = false) Long routeId,
                                      @RequestParam(required = false) String sourceNote) {
        guard.require(AdminPermission.MEDIA_UPLOAD);
        MediaService.StoredAsset asset = mediaService.store(file, stationId, facilityId, routeId, sourceNote);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("assetId", asset.getId());
        result.put("assetCode", asset.getAssetCode());
        result.put("deduplicated", asset.isDeduplicated());
        result.put("exifSegmentsRemoved", asset.getRemovedSegments());
        result.put("privacyStatus", "PENDING");
        result.put("message", asset.isDeduplicated()
                ? "该设施下已存在同一张照片，未重复保存"
                : "已保存并完成元数据清理，等待隐私审核后才可在乘客端显示");
        auditService.record("MEDIA_UPLOAD", "MEDIA_ASSET", asset.getId(), "SUCCESS",
                "code=" + asset.getAssetCode() + "，去重=" + asset.isDeduplicated());
        return result;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) Long facilityId,
                                          @RequestParam(required = false) Long routeId,
                                          @RequestParam(required = false) String status) {
        guard.require(AdminPermission.MEDIA_UPLOAD);
        return mediaService.list(facilityId, routeId, status);
    }

    @PostMapping("/{assetId}/privacy-review")
    public Map<String, Object> review(@PathVariable long assetId, @RequestBody PrivacyRequest request) {
        guard.require(AdminPermission.MEDIA_PRIVACY_REVIEW);
        Map<String, Object> result = mediaService.reviewPrivacy(assetId, request.getDecision(), request.getNote());
        auditService.record("MEDIA_PRIVACY_REVIEW", "MEDIA_ASSET", assetId, "SUCCESS",
                "结论=" + result.get("privacyStatus") + "，说明=" + request.getNote());
        return result;
    }
}
