package cn.metro2.toilet.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class FacilityCandidateService {
    private final JdbcTemplate jdbcTemplate;

    public FacilityCandidateService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 历史公开资料候选。publicOnly=true 时只返回来源已确认允许对外展示的记录，
     * 未获许可的候选只在后台审核视图里可见，不进入乘客端接口。
     */
    public List<Map<String, Object>> listByStation(long stationId, boolean publicOnly) {
        String sql = "SELECT c.id, c.candidate_code AS candidateCode, "
                + "c.candidate_type AS candidateType, c.candidate_name AS candidateName, "
                + "c.location_desc AS locationDesc, c.source_document_date AS sourceDocumentDate, "
                + "c.source_pdf_page_index AS sourcePdfPageIndex, c.source_legend AS sourceLegend, "
                + "c.source_note AS sourceNote, c.verification_status AS verificationStatus, "
                + "c.current_status AS currentStatus, c.is_navigation_eligible AS navigationEligible, "
                + "ds.source_name AS sourceName, ds.source_url AS sourceUrl, "
                + "ds.display_allowed AS displayAllowed, ds.redistribution_allowed AS redistributionAllowed "
                + "FROM facility_source_candidate c "
                + "JOIN data_source ds ON ds.id = c.source_id "
                + "WHERE c.station_id = ? AND c.current_status = 'HISTORICAL_REFERENCE' "
                + (publicOnly ? "AND ds.display_allowed = 'ALLOWED' " : "")
                + "ORDER BY c.id";
        return jdbcTemplate.queryForList(sql, stationId);
    }

    /** 候选数据对外可见性说明，便于前端如实提示“未获展示许可”，而不是笼统显示“无资料”。 */
    public Map<String, Object> accessSummary(long stationId) {
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_source_candidate WHERE station_id = ?", Integer.class, stationId);
        Integer visible = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_source_candidate c JOIN data_source ds ON ds.id = c.source_id "
                        + "WHERE c.station_id = ? AND ds.display_allowed = 'ALLOWED'", Integer.class, stationId);
        List<Map<String, Object>> sources = jdbcTemplate.queryForList(
                "SELECT ds.source_name AS sourceName, ds.permission_status AS permissionStatus, "
                        + "ds.display_allowed AS displayAllowed, ds.redistribution_allowed AS redistributionAllowed, "
                        + "COUNT(c.id) AS candidateCount FROM facility_source_candidate c "
                        + "JOIN data_source ds ON ds.id = c.source_id WHERE c.station_id = ? "
                        + "GROUP BY ds.id, ds.source_name, ds.permission_status, ds.display_allowed, "
                        + "ds.redistribution_allowed", stationId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("stationId", stationId);
        result.put("total", total == null ? 0 : total);
        result.put("publiclyVisible", visible == null ? 0 : visible);
        result.put("restricted", (total == null ? 0 : total) - (visible == null ? 0 : visible));
        result.put("sources", sources);
        result.put("message", (visible == null || visible == 0) && total != null && total > 0
                ? "该站存在历史资料候选，但来源许可尚未确认允许对外展示，仅可在后台查阅。" : null);
        return result;
    }
}
