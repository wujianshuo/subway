package cn.metro2.toilet.service;

import cn.metro2.toilet.dto.FacilityResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class FacilityService {
    private final JdbcTemplate jdbcTemplate;

    public FacilityService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<FacilityResponse> listByStation(long stationId) {
        String sql = "SELECT f.id, f.facility_code, f.facility_name, f.facility_type, "
                + "f.location_desc, f.paid_area_status, f.has_mother_baby, f.verification_status, "
                + "CASE WHEN nt.id IS NOT NULL AND nt.verified = 1 "
                + "AND nt.nav_eligibility = 'VERIFIED_ENTRANCE' THEN TRUE ELSE FALSE END AS nav_verified, "
                + "nt.target_type, nt.target_name, nt.longitude, nt.latitude, nt.coordinate_system "
                + "FROM metro_facility f LEFT JOIN facility_navigation_target nt ON nt.facility_id = f.id "
                + "WHERE f.station_id = ? AND f.status = 'ACTIVE' AND f.verification_status = 'VERIFIED' "
                + "ORDER BY f.id, nt.id";
        return jdbcTemplate.query(sql, (rs, rowNum) -> new FacilityResponse(
                rs.getLong("id"), rs.getString("facility_code"), rs.getString("facility_name"),
                rs.getString("facility_type"), rs.getString("location_desc"),
                rs.getString("paid_area_status"), (rs.getObject("has_mother_baby") == null ? null : rs.getBoolean("has_mother_baby")),
                rs.getString("verification_status"), rs.getBoolean("nav_verified"),
                rs.getString("target_type"), rs.getString("target_name"),
                rs.getObject("longitude", Double.class), rs.getObject("latitude", Double.class),
                rs.getString("coordinate_system")
        ), stationId);
    }

    public List<FacilityResponse> listMapTargets() {
        String sql = "SELECT f.id, f.facility_code, f.facility_name, f.facility_type, "
                + "f.location_desc, f.paid_area_status, f.has_mother_baby, f.verification_status, "
                + "TRUE AS nav_verified, nt.target_type, nt.target_name, nt.longitude, nt.latitude, "
                + "nt.coordinate_system FROM metro_facility f "
                + "JOIN facility_navigation_target nt ON nt.facility_id = f.id "
                + "WHERE f.status = 'ACTIVE' AND f.verification_status = 'VERIFIED' AND nt.verified = 1 "
                + "AND nt.nav_eligibility = 'VERIFIED_ENTRANCE' "
                + "ORDER BY f.id";
        return jdbcTemplate.query(sql, (rs, rowNum) -> new FacilityResponse(
                rs.getLong("id"), rs.getString("facility_code"), rs.getString("facility_name"),
                rs.getString("facility_type"), rs.getString("location_desc"),
                rs.getString("paid_area_status"), (rs.getObject("has_mother_baby") == null ? null : rs.getBoolean("has_mother_baby")),
                rs.getString("verification_status"), rs.getBoolean("nav_verified"),
                rs.getString("target_type"), rs.getString("target_name"),
                rs.getObject("longitude", Double.class), rs.getObject("latitude", Double.class),
                rs.getString("coordinate_system")
        ));
    }
}
