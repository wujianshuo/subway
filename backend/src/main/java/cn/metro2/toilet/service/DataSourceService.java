package cn.metro2.toilet.service;

import cn.metro2.toilet.security.CurrentAdmin;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/**
 * 数据来源与许可登记。
 * 未确认许可的来源保持禁用，且其候选数据不会进入乘客端接口。
 */
@Service
public class DataSourceService {
    private static final Set<String> TRISTATE = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "ALLOWED", "NOT_ALLOWED", "UNKNOWN", "LOCAL_REFERENCE_PREVIEW", "NOT_FOR_REDISTRIBUTION")));
    private static final Set<String> PERMISSIONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "APPROVED", "PENDING_REVIEW", "REJECTED", "RESTRICTED")));

    private final JdbcTemplate jdbcTemplate;

    public DataSourceService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static class SourceUpdate {
        private String sourceName;
        private String sourceUrl;
        private String accessMethod;
        private String permissionStatus;
        private String reuseLicense;
        private Boolean enabled;
        private String notes;
        private String autoCollectAllowed;
        private String storageAllowed;
        private String displayAllowed;
        private String redistributionAllowed;
        private String attributionRequirement;
        private String licenseReviewEvidence;
        private String accessFrequency;
        public SourceUpdate() { }
        public String getSourceName() { return sourceName; }
        public void setSourceName(String sourceName) { this.sourceName = sourceName; }
        public String getSourceUrl() { return sourceUrl; }
        public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }
        public String getAccessMethod() { return accessMethod; }
        public void setAccessMethod(String accessMethod) { this.accessMethod = accessMethod; }
        public String getPermissionStatus() { return permissionStatus; }
        public void setPermissionStatus(String permissionStatus) { this.permissionStatus = permissionStatus; }
        public String getReuseLicense() { return reuseLicense; }
        public void setReuseLicense(String reuseLicense) { this.reuseLicense = reuseLicense; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
        public String getNotes() { return notes; }
        public void setNotes(String notes) { this.notes = notes; }
        public String getAutoCollectAllowed() { return autoCollectAllowed; }
        public void setAutoCollectAllowed(String autoCollectAllowed) { this.autoCollectAllowed = autoCollectAllowed; }
        public String getStorageAllowed() { return storageAllowed; }
        public void setStorageAllowed(String storageAllowed) { this.storageAllowed = storageAllowed; }
        public String getDisplayAllowed() { return displayAllowed; }
        public void setDisplayAllowed(String displayAllowed) { this.displayAllowed = displayAllowed; }
        public String getRedistributionAllowed() { return redistributionAllowed; }
        public void setRedistributionAllowed(String redistributionAllowed) { this.redistributionAllowed = redistributionAllowed; }
        public String getAttributionRequirement() { return attributionRequirement; }
        public void setAttributionRequirement(String attributionRequirement) { this.attributionRequirement = attributionRequirement; }
        public String getLicenseReviewEvidence() { return licenseReviewEvidence; }
        public void setLicenseReviewEvidence(String licenseReviewEvidence) { this.licenseReviewEvidence = licenseReviewEvidence; }
        public String getAccessFrequency() { return accessFrequency; }
        public void setAccessFrequency(String accessFrequency) { this.accessFrequency = accessFrequency; }
    }

    public List<Map<String, Object>> list() {
        return jdbcTemplate.queryForList(
                "SELECT ds.id, ds.source_code AS sourceCode, ds.source_name AS sourceName, "
                        + "ds.source_type AS sourceType, ds.source_url AS sourceUrl, ds.access_method AS accessMethod, "
                        + "ds.permission_status AS permissionStatus, ds.reuse_license AS reuseLicense, ds.enabled, "
                        + "ds.notes, ds.access_frequency AS accessFrequency, ds.storage_allowed AS storageAllowed, "
                        + "ds.display_allowed AS displayAllowed, ds.redistribution_allowed AS redistributionAllowed, "
                        + "ds.attribution_requirement AS attributionRequirement, ds.last_checked_at AS lastCheckedAt, "
                        + "ds.last_success_at AS lastSuccessAt, ds.auto_collect_allowed AS autoCollectAllowed, "
                        + "ds.license_reviewed_by AS licenseReviewedBy, ds.license_review_evidence AS licenseReviewEvidence, "
                        + "(SELECT COUNT(*) FROM crawl_raw_record rr WHERE rr.source_id = ds.id) AS rawRecordCount, "
                        + "(SELECT COUNT(*) FROM metro_facility f WHERE f.source_id = ds.id) AS facilityCount, "
                        + "(SELECT COUNT(*) FROM facility_source_candidate c WHERE c.source_id = ds.id) AS candidateCount "
                        + "FROM data_source ds ORDER BY ds.id");
    }

    @Transactional
    public Map<String, Object> update(long sourceId, SourceUpdate update) {
        String reviewer = CurrentAdmin.require().identity();
        Map<String, Object> current = load(sourceId);
        List<String> sets = new java.util.ArrayList<String>();
        List<Object> args = new java.util.ArrayList<Object>();
        addText(sets, args, "source_name", update.getSourceName(), 200, "数据来源名称");
        addText(sets, args, "source_url", update.getSourceUrl(), 1000, "数据来源网址");
        addText(sets, args, "access_method", update.getAccessMethod(), 40, "获取方式");
        addText(sets, args, "reuse_license", update.getReuseLicense(), 500, "许可条款");
        addText(sets, args, "notes", update.getNotes(), 1000, "备注");
        addText(sets, args, "attribution_requirement", update.getAttributionRequirement(), 500, "署名要求");
        addText(sets, args, "access_frequency", update.getAccessFrequency(), 40, "允许访问频率");
        addText(sets, args, "license_review_evidence", update.getLicenseReviewEvidence(), 1000, "核验依据");
        addEnum(sets, args, "permission_status", update.getPermissionStatus(), PERMISSIONS, "许可核验状态");
        addEnum(sets, args, "storage_allowed", update.getStorageAllowed(), TRISTATE, "是否允许存储");
        addEnum(sets, args, "display_allowed", update.getDisplayAllowed(), TRISTATE, "是否允许展示");
        addEnum(sets, args, "redistribution_allowed", update.getRedistributionAllowed(), TRISTATE, "是否允许再分发");
        addEnum(sets, args, "auto_collect_allowed", update.getAutoCollectAllowed(), TRISTATE, "是否允许自动采集");
        if (update.getEnabled() != null) {
            // 许可未确认或依据缺失时，不允许启用来源；避免“数据能访问就默认放开”。
            String permission = chosen(update.getPermissionStatus(), String.valueOf(current.get("permission_status")));
            String evidence = chosen(update.getLicenseReviewEvidence(),
                    current.get("license_review_evidence") == null ? null : String.valueOf(current.get("license_review_evidence")));
            if (Boolean.TRUE.equals(update.getEnabled()) && !"APPROVED".equals(permission)) {
                throw badRequest("许可核验状态为 APPROVED 之后才能启用该来源");
            }
            if (Boolean.TRUE.equals(update.getEnabled()) && isBlank(evidence)) {
                throw badRequest("启用来源前必须填写许可核验依据");
            }
            if (Boolean.TRUE.equals(update.getEnabled())
                    && !"NOT_ALLOWED".equals(chosen(update.getAutoCollectAllowed(),
                    String.valueOf(current.get("auto_collect_allowed"))))) {
                throw badRequest("启用自动采集前请先确认 auto_collect_allowed；未确认时应设为 NOT_ALLOWED");
            }
            sets.add("enabled=?");
            args.add(Boolean.TRUE.equals(update.getEnabled()) ? 1 : 0);
        }
        if (sets.isEmpty()) {
            throw badRequest("没有需要更新的内容");
        }
        sets.add("license_reviewed_by=?");
        args.add(reviewer);
        sets.add("last_checked_at=NOW()");
        sets.add("updated_at=NOW()");
        args.add(sourceId);
        jdbcTemplate.update("UPDATE data_source SET " + String.join(", ", sets) + " WHERE id=?", args.toArray());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("sourceId", sourceId);
        result.put("licenseReviewedBy", reviewer);
        result.put("updatedFields", sets.size() - 3);
        return result;
    }

    /** 许可核验记录：即使没有修改字段，也要留下核验人和时间。 */
    @Transactional
    public Map<String, Object> recordReview(long sourceId, String evidence) {
        String reviewer = CurrentAdmin.require().identity();
        load(sourceId);
        if (isBlank(evidence) || evidence.trim().length() > 1000) {
            throw badRequest("核验依据必填，且不超过1000字");
        }
        jdbcTemplate.update("UPDATE data_source SET license_review_evidence=?, license_reviewed_by=?, "
                + "last_checked_at=NOW(), updated_at=NOW() WHERE id=?", evidence.trim(), reviewer, sourceId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("sourceId", sourceId);
        result.put("licenseReviewedBy", reviewer);
        return result;
    }

    private Map<String, Object> load(long sourceId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM data_source WHERE id = ?", sourceId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "数据来源不存在");
        }
    }

    private void addText(List<String> sets, List<Object> args, String column, String value, int max, String label) {
        if (value == null) {
            return;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw badRequest(label + "不能超过" + max + "字");
        }
        sets.add(column + "=?");
        args.add(trimmed.isEmpty() ? null : trimmed);
    }

    private void addEnum(List<String> sets, List<Object> args, String column, String value, Set<String> allowed, String label) {
        if (value == null) {
            return;
        }
        String upper = value.trim().toUpperCase();
        if (!allowed.contains(upper)) {
            throw badRequest(label + "取值无效，可选：" + String.join("、", new java.util.ArrayList<String>(allowed)));
        }
        sets.add(column + "=?");
        args.add(upper);
    }

    private static String chosen(String candidate, String fallback) {
        return isBlank(candidate) ? fallback : candidate.trim().toUpperCase();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
