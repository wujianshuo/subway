package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.DataSourceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据来源与许可管理，仅数据管理员和超级管理员可写。 */
@RestController
@RequestMapping("/api/v1/admin/data-sources")
public class AdminSourceController {
    private final DataSourceService dataSourceService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminSourceController(DataSourceService dataSourceService, AdminAccessGuard guard,
                                 AdminAuditService auditService) {
        this.dataSourceService = dataSourceService;
        this.guard = guard;
        this.auditService = auditService;
    }

    public static class ReviewRequest {
        private String evidence;
        public ReviewRequest() { }
        public String getEvidence() { return evidence; }
        public void setEvidence(String evidence) { this.evidence = evidence; }
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        guard.require(AdminPermission.DATA_SOURCE_MANAGE);
        return dataSourceService.list();
    }

    @PutMapping("/{sourceId}")
    public Map<String, Object> update(@PathVariable long sourceId, @RequestBody DataSourceService.SourceUpdate update) {
        guard.require(AdminPermission.DATA_SOURCE_MANAGE);
        Map<String, Object> result = dataSourceService.update(sourceId, update);
        auditService.record("DATA_SOURCE_UPDATE", "DATA_SOURCE", sourceId, "SUCCESS",
                "更新字段数=" + result.get("updatedFields"));
        return result;
    }

    @PostMapping("/{sourceId}/license-review")
    public Map<String, Object> review(@PathVariable long sourceId, @RequestBody ReviewRequest request) {
        guard.require(AdminPermission.DATA_SOURCE_MANAGE);
        Map<String, Object> result = dataSourceService.recordReview(sourceId, request.getEvidence());
        auditService.record("DATA_SOURCE_LICENSE_REVIEW", "DATA_SOURCE", sourceId, "SUCCESS",
                "核验依据=" + request.getEvidence());
        return result;
    }

    @GetMapping("/permission-options")
    public Map<String, Object> options() {
        guard.require(AdminPermission.DATA_SOURCE_MANAGE);
        Map<String, Object> options = new LinkedHashMap<String, Object>();
        options.put("permissionStatus", Arrays.asList("APPROVED", "PENDING_REVIEW", "REJECTED", "RESTRICTED"));
        options.put("licenseState", Arrays.asList("ALLOWED", "NOT_ALLOWED", "UNKNOWN",
                "LOCAL_REFERENCE_PREVIEW", "NOT_FOR_REDISTRIBUTION"));
        return options;
    }
}
