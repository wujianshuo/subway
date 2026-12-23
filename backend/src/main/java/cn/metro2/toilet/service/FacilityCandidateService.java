package cn.metro2.toilet.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class FacilityCandidateService {
    private final JdbcTemplate jdbcTemplate;

    public FacilityCandidateService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 返回历史公开资料中的候选位置，仅供核实参考。
     * 该查询不会返回正式设施导航坐标，也不会让候选数据参与地图导航。
     */
    public List<Map<String, Object>> listByStation(long stationId) {
        String sql = "SELECT c.id, c.candidate_code AS candidateCode, "
                + "c.candidate_type AS candidateType, c.candidate_name AS candidateName, "
                + "c.location_desc AS locationDesc, c.source_document_date AS sourceDocumentDate, "
                + "c.source_pdf_page_index AS sourcePdfPageIndex, c.source_legend AS sourceLegend, "
                + "c.source_note AS sourceNote, c.verification_status AS verificationStatus, "
                + "c.current_status AS currentStatus, c.is_navigation_eligible AS navigationEligible, "
                + "ds.source_name AS sourceName, ds.source_url AS sourceUrl "
                + "FROM facility_source_candidate c "
                + "JOIN data_source ds ON ds.id = c.source_id "
                + "WHERE c.station_id = ? AND c.current_status = 'HISTORICAL_REFERENCE' "
                + "ORDER BY c.id";
        return jdbcTemplate.queryForList(sql, stationId);
    }
}
