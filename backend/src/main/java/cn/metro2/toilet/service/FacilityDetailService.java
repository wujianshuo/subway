package cn.metro2.toilet.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 乘客端设施详情和站内路线。
 * 只输出已核实发布的设施；未核实的字段返回 null，由前端显示“未核实”，不得显示为“无”。
 * 照片只输出已通过隐私审核的资源。
 */
@Service
public class FacilityDetailService {
    private final JdbcTemplate jdbcTemplate;
    private final FacilityTagService tagService;
    /**
     * 未核实设施默认返回 404；只有显式打开候选展示开关时才返回，并带 disclosure 标记。
     * 与周边检索共用同一开关，避免出现"详情能打开、清单里却看不到"的口径矛盾。
     */
    private final boolean candidatesPublicDisplay;

    public FacilityDetailService(JdbcTemplate jdbcTemplate, FacilityTagService tagService,
                                 @Value("${app.candidates.public-display:false}") boolean candidatesPublicDisplay) {
        this.jdbcTemplate = jdbcTemplate;
        this.tagService = tagService;
        this.candidatesPublicDisplay = candidatesPublicDisplay;
    }

    public Map<String, Object> detail(long facilityId) {
        Map<String, Object> facility = loadFacility(facilityId);
        String status = String.valueOf(facility.get("status"));
        String verification = String.valueOf(facility.get("verification_status"));
        boolean published = "ACTIVE".equals(status) && "VERIFIED".equals(verification);
        if (!published && (!"ACTIVE".equals(status) || !candidatesPublicDisplay)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该设施尚未完成核实发布，暂不对外提供");
        }
        List<Map<String, Object>> targets = jdbcTemplate.queryForList(
                "SELECT id, target_type AS targetType, target_name AS targetName, longitude, latitude, "
                        + "coordinate_system AS coordinateSystem, precision_level AS precisionLevel, verified, "
                        + "verification_note AS verificationNote, nav_eligibility AS navEligibility "
                        + "FROM facility_navigation_target "
                        + "WHERE facility_id = ? AND verified = 1 ORDER BY id", facilityId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", facility.get("id"));
        result.put("facilityCode", facility.get("facility_code"));
        result.put("facilityName", facility.get("facility_name"));
        result.put("facilityType", facility.get("facility_type"));
        result.put("stationId", facility.get("station_id"));
        result.put("stationName", facility.get("station_name"));
        result.put("stationOrder", facility.get("station_order"));
        result.put("inStation", triState(facility.get("in_station")));
        result.put("paidAreaStatus", facility.get("paid_area_status"));
        result.put("floorDesc", facility.get("floor_desc"));
        result.put("exitNo", facility.get("exit_no"));
        result.put("locationDesc", facility.get("location_desc"));
        result.put("toiletGender", facility.get("toilet_gender"));
        result.put("maleFacilityDesc", facility.get("male_facility_desc"));
        result.put("femaleFacilityDesc", facility.get("female_facility_desc"));
        result.put("hasMotherBaby", triState(facility.get("has_mother_baby")));
        result.put("motherBabyLocationDesc", facility.get("mother_baby_location_desc"));
        result.put("hasAccessibleFacility", triState(facility.get("has_accessible_facility")));
        result.put("accessibleLocationDesc", facility.get("accessible_location_desc"));
        result.put("operatingStatus", facility.get("operating_status"));
        result.put("openTimeDesc", facility.get("open_time_desc"));
        result.put("verificationStatus", facility.get("verification_status"));
        result.put("lastVerifiedAt", facility.get("last_verified_at"));
        result.put("verifiedBy", facility.get("verified_by"));
        result.put("sourceName", facility.get("source_name"));
        result.put("navTargetNote", facility.get("nav_target_note"));
        result.put("navigationTargets", targets);
        Map<String, Object> primary = null;
        for (Map<String, Object> candidate : targets) {
            // 只有现场核实过的入口才算可精准导航；地图参考点和建筑线索不能作为本系统的核实目标。
            if ("VERIFIED_ENTRANCE".equals(String.valueOf(candidate.get("navEligibility")))) {
                primary = candidate;
                break;
            }
        }
        result.put("navigationTargets", primary == null ? new ArrayList<Map<String, Object>>() : targets);
        result.put("navigationMode", primary == null
                ? (targets.isEmpty() ? "NO_VERIFIED_TARGET" : "NO_NAVIGABLE_TARGET")
                : primary.get("target_type"));
        result.put("navigationReady", Boolean.valueOf(primary != null));
        result.put("navEligibility", primary == null
                ? (targets.isEmpty() ? "NOT_NAVIGABLE" : String.valueOf(targets.get(0).get("navEligibility"))) 
                : primary.get("navEligibility"));
        result.put("routes", listPublishedRoutes(facilityId));
        result.put("disclosure", published ? "VERIFIED" : "UNVERIFIED_LEAD");
        Set<String> manualTags = tagService.manualTags(facilityId);
        result.putAll(FacilityTagService.summarize(facility, FacilityTagService.deriveFromColumns(facility), manualTags));
        return result;
    }

    public List<Map<String, Object>> listPublishedRoutes(long facilityId) {
        List<Map<String, Object>> routes = jdbcTemplate.queryForList(
                "SELECT id, facility_id AS facilityId, route_name AS routeName, route_type AS routeType, "
                        + "start_point_desc AS startPointDesc, end_point_desc AS endPointDesc, "
                        + "route_status AS routeStatus, verified_at AS verifiedAt FROM facility_route "
                        + "WHERE facility_id = ? AND route_status = 'PUBLISHED' ORDER BY id", facilityId);
        for (Map<String, Object> route : routes) {
            route.put("steps", listSteps(((Number) route.get("id")).longValue()));
        }
        return routes;
    }

    private List<Map<String, Object>> listSteps(long routeId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT st.step_order AS stepOrder, st.instruction, st.landmark, st.direction, "
                        + "st.distance_desc AS distanceDesc, st.floor_desc AS floorDesc, st.step_note AS stepNote, "
                        + "ma.asset_code AS assetCode, ma.file_path AS filePath, ma.media_type AS mediaType, "
                        + "ma.privacy_review_status AS privacyStatus, ma.image_width AS imageWidth, "
                        + "ma.image_height AS imageHeight "
                        + "FROM facility_route_step st LEFT JOIN media_asset ma ON ma.id = st.media_asset_id "
                        + "WHERE st.route_id = ? ORDER BY st.step_order", routeId);
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            boolean photoUsable = "APPROVED".equals(String.valueOf(row.get("privacyStatus")));
            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("stepOrder", row.get("stepOrder"));
            step.put("instruction", row.get("instruction"));
            step.put("landmark", row.get("landmark"));
            step.put("direction", row.get("direction"));
            step.put("floorDesc", row.get("floorDesc"));
            step.put("distanceDesc", row.get("distanceDesc"));
            step.put("stepNote", row.get("stepNote"));
            step.put("photoUrl", photoUsable ? "/api/v1/photo-assets/" + row.get("assetCode") : null);
            step.put("photoStatus", photoUsable ? "APPROVED"
                    : (row.get("assetCode") == null ? "NO_PHOTO" : "PRIVACY_PENDING"));
            steps.add(step);
        }
        return steps;
    }

    /**
     * 三态字段：null 表示未核实，不等同于"没有"。
     * TINYINT(1) 经 Connector/J 返回 Boolean，必须一起处理，否则布尔值会原样输出成 true/false。
     */
    private static String triState(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue() ? "YES" : "NO";
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0 ? "YES" : "NO";
        }
        String text = String.valueOf(value).trim();
        if ("true".equalsIgnoreCase(text)) {
            return "YES";
        }
        if ("false".equalsIgnoreCase(text)) {
            return "NO";
        }
        return text.isEmpty() ? null : text;
    }

    private Map<String, Object> loadFacility(long facilityId) {
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT f.*, s.station_name, s.station_order, ds.source_name FROM metro_facility f "
                            + "JOIN metro_station s ON s.id = f.station_id "
                            + "LEFT JOIN data_source ds ON ds.id = f.source_id WHERE f.id = ?", facilityId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设施不存在");
        }
    }
}
