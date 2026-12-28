package cn.metro2.toilet.service;

import org.springframework.http.HttpStatus;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 站点详情与设施统计。只统计已核实发布的数据，未核实数量单独给出，不混为一个数字。 */
@Service
public class StationDetailService {
    private final JdbcTemplate jdbcTemplate;

    public StationDetailService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> detail(long stationId) {
        Map<String, Object> station;
        try {
            station = jdbcTemplate.queryForMap(
                    "SELECT s.id, s.station_code AS stationCode, s.station_name AS stationName, "
                            + "s.station_order AS stationOrder, s.longitude, s.latitude, "
                            + "s.coordinate_system AS coordinateSystem, s.is_transfer AS isTransfer, "
                            + "s.transfer_lines AS transferLines, s.data_status AS dataStatus, "
                            + "s.source_note AS sourceNote, l.line_name AS lineName "
                            + "FROM metro_station s JOIN metro_line l ON l.id = s.line_id WHERE s.id = ?", stationId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "站点不存在");
        }
        Integer verified = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM metro_facility WHERE station_id = ? AND status='ACTIVE' "
                        + "AND verification_status='VERIFIED'", Integer.class, stationId);
        Integer drafts = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM metro_facility WHERE station_id = ? AND status='DRAFT'", Integer.class, stationId);
        Integer candidates = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_source_candidate WHERE station_id = ?", Integer.class, stationId);
        Integer routes = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_route r JOIN metro_facility f ON f.id = r.facility_id "
                        + "WHERE f.station_id = ? AND r.route_status='PUBLISHED'", Integer.class, stationId);
        Map<String, Object> result = new LinkedHashMap<String, Object>(station);
        result.put("verifiedFacilityCount", verified == null ? 0 : verified);
        result.put("draftFacilityCount", drafts == null ? 0 : drafts);
        result.put("historicalCandidateCount", candidates == null ? 0 : candidates);
        result.put("publishedRouteCount", routes == null ? 0 : routes);
        // 坐标为空时前端必须显示“坐标待核实”，不能退化为站点中心点导航。
        result.put("coordinateVerified", station.get("coordinate_system") != null
                && "VERIFIED".equals(String.valueOf(station.get("dataStatus"))));
        return result;
    }

    public List<Map<String, Object>> lineStations() {
        return jdbcTemplate.queryForList(
                "SELECT s.id, s.station_code AS stationCode, s.station_name AS stationName, "
                        + "s.station_order AS stationOrder, s.data_status AS dataStatus "
                        + "FROM metro_station s ORDER BY s.station_order");
    }
}
