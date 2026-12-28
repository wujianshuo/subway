package cn.metro2.toilet.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 站点周边厕所聚合：站内取自已发布设施，站外实时取高德 POI。
 *
 * <p>业务边界固定 500 米，不接受调用方放大半径；返回前用站点坐标再算一次直线距离过滤。
 *
 * <p>数据边界：高德 POI 不入库，只作为第三方参考位置；未核实设施不会因为接口返回而被当作正式数据。
 */
@Service
public class NearbyToiletService {
    /** 业务固定检索半径，米。任务书要求不得由前端扩大。 */
    public static final int FIXED_RADIUS = 500;

    private static final String SQL_FACILITY = "select f.id as facility_id, f.facility_code, f.facility_name, f.facility_type,"
            + " f.toilet_gender, f.location_desc, f.in_station, f.floor_desc, f.exit_no, f.has_mother_baby,"
            + " f.has_accessible_facility, f.male_facility_desc, f.female_facility_desc, f.paid_area_status,"
            + " f.verification_status, f.operating_status, f.last_verified_at,"
            + " nt.id as target_id, nt.longitude, nt.latitude, nt.target_name, nt.coordinate_system,"
            + " nt.precision_level, nt.verified as target_verified, nt.target_type, nt.nav_eligibility";

    private final JdbcTemplate jdbcTemplate;
    private final AmapWebServiceClient amapClient;
    private final ToiletMediaService mediaService;
    private final MediaAttributionService attributionService;
    private final FacilityTagService tagService;
    private final boolean candidatesPublicDisplay;

    public NearbyToiletService(JdbcTemplate jdbcTemplate, AmapWebServiceClient amapClient,
                               ToiletMediaService mediaService, MediaAttributionService attributionService,
                               FacilityTagService tagService,
                               @Value("${app.candidates.public-display:false}") boolean candidatesPublicDisplay) {
        this.jdbcTemplate = jdbcTemplate;
        this.amapClient = amapClient;
        this.mediaService = mediaService;
        this.attributionService = attributionService;
        this.tagService = tagService;
        this.candidatesPublicDisplay = candidatesPublicDisplay;
    }

    /** 站点缺少坐标时抛出，由接口层翻译成明确提示。 */
    public static class StationCoordinateMissingException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public StationCoordinateMissingException(String stationName) {
            super("站点「" + stationName + "」还没有坐标。请在后台执行站点地理编码。");
        }
    }

    public static class StationNotFoundException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public StationNotFoundException(long stationId) {
            super("未找到站点 " + stationId + "。");
        }
    }
    public Map<String, Object> nearby(long stationId, Integer requestedRadius) {
        List<Map<String, Object>> stations = jdbcTemplate.queryForList(
                "select id, station_code, station_name, station_order, longitude, latitude, coordinate_system"
                        + " from metro_station where id = ?", stationId);
        if (stations.isEmpty()) {
            throw new StationNotFoundException(stationId);
        }
        Map<String, Object> station = stations.get(0);
        BigDecimal longitude = (BigDecimal) station.get("longitude");
        BigDecimal latitude = (BigDecimal) station.get("latitude");
        if (longitude == null || latitude == null) {
            throw new StationCoordinateMissingException(String.valueOf(station.get("station_name")));
        }
        Double centerLng = Double.valueOf(longitude.doubleValue());
        Double centerLat = Double.valueOf(latitude.doubleValue());

        List<String> notices = new ArrayList<String>();
        if (requestedRadius != null && requestedRadius.intValue() != FIXED_RADIUS) {
            notices.add("检索半径固定为 " + FIXED_RADIUS + " 米，传入的 radius=" + requestedRadius.intValue() + " 未被采用。");
        }

        List<Map<String, Object>> published = jdbcTemplate.queryForList(SQL_FACILITY
                + " from metro_facility f left join facility_navigation_target nt on nt.facility_id = f.id"
                + " where f.station_id = ? and f.status = 'ACTIVE' and f.verification_status = 'VERIFIED'"
                + " order by f.id, nt.id", stationId);
        List<Map<String, Object>> inStation = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> verifiedOutside = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> unknownScope = new ArrayList<Map<String, Object>>();
        int facilityExcluded = 0;
        for (Map<String, Object> row : published) {
            row.put("straightLineMeters", distanceFromStation(centerLng, centerLat, row));
            String flag = plain(row.get("in_station"));
            int meters = ((Number) row.get("straightLineMeters")).intValue();
            if ("1".equals(flag)) {
                inStation.add(row);
            } else if ("0".equals(flag)) {
                // 库内站外设施同样受 500 米业务边界约束，超出即不计入本站结果。
                if (meters >= 0 && meters <= FIXED_RADIUS) {
                    verifiedOutside.add(row);
                } else {
                    facilityExcluded++;
                }
            } else {
                unknownScope.add(row);
            }
        }
        boolean detailVisible = candidatesPublicDisplay;
        List<Map<String, Object>> pending = new ArrayList<Map<String, Object>>();
        if (detailVisible) {
            pending = jdbcTemplate.queryForList(SQL_FACILITY
                    + " from metro_facility f left join facility_navigation_target nt on nt.facility_id = f.id"
                    + " where f.station_id = ? and f.status = 'ACTIVE' and f.verification_status <> 'VERIFIED'"
                    + " order by f.id, nt.id", stationId);
            for (Map<String, Object> row : pending) {
                row.put("straightLineMeters", distanceFromStation(centerLng, centerLat, row));
            }
        }
        List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        if (detailVisible) {
            candidates = jdbcTemplate.queryForList(
                    "select candidate_code, candidate_name, candidate_type, location_desc, source_document_date,"
                            + " source_legend, verification_status, is_navigation_eligible"
                            + " from facility_source_candidate where station_id = ? order by id", stationId);
        }

        List<Map<String, Object>> outside = new ArrayList<Map<String, Object>>();
        String outsideSource;
        if (!amapClient.isConfigured()) {
            outsideSource = "SKIPPED_NO_KEY";
            notices.add("后端未配置高德 Web服务 Key，站外检索交由前端高德 JS API 完成。");
        } else {
            outside = amapClient.searchNearbyToilets(longitude, latitude, FIXED_RADIUS, 25);
            String failure = amapClient.getLastError();
            if (failure != null) {
                outsideSource = "AMAP_KEY_REJECTED";
                outside = new ArrayList<Map<String, Object>>();
                notices.add("后端高德 Web服务 调用失败：" + failure + "，本次改由前端高德 JS API 检索。");
            } else {
                outsideSource = "AMAP_WEB_SERVICE";
                notices.add("站外结果来自高德地图 POI，仅作参考，不代表完整清单，未经现场核实不能作为可用厕所。");
            }
        }
        int returned = outside.size();
        outside = filterWithinRadius(outside, centerLng, centerLat);
        int excluded = returned - outside.size();
        if (excluded > 0) {
            notices.add("有 " + excluded + " 个候选点超出 500 米，已按业务边界剔除。");
        }
        if (!detailVisible && hasCandidateRows(stationId)) {
            notices.add("该站有历史资料线索，因来源许可未确认暂不对外展示。");
        }
        notices.add("站内设施不以站点中心点作为导航目标。");

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("station", station);
        result.put("radiusMeters", FIXED_RADIUS);
        result.put("radiusPolicy", "FIXED_" + FIXED_RADIUS);
        result.put("center", longitude.toPlainString() + "," + latitude.toPlainString());
        result.put("coordinateSystem", station.get("coordinate_system") == null
                ? "GCJ02" : station.get("coordinate_system"));
        result.put("inStationFacilities", inStation);
        result.put("verifiedOutsideFacilities", verifiedOutside);
        result.put("unknownScopeFacilities", unknownScope);
        result.put("pendingFacilities", pending);
        result.put("historicalCandidates", candidates);
        result.put("outsideAmapPois", outside);
        result.put("outsideSource", outsideSource);
        result.put("outsideExcludedBeyondRadius", excluded);
        result.put("facilityExcludedBeyondRadius", facilityExcluded);
        result.put("candidatesPublicDisplay", Boolean.valueOf(detailVisible));
        attachScopeAndMedia(inStation, verifiedOutside, unknownScope, pending, outside);
        attachCandidateScope(candidates);
        result.put("counts", buildCounts(inStation, verifiedOutside, unknownScope, pending, candidates, outside, excluded));
        result.put("notices", notices);
        result.put("attribution", "含高德地图数据");
        return result;
    }

    private boolean hasCandidateRows(long stationId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from facility_source_candidate where station_id = ?", Integer.class, stationId);
        return count != null && count.intValue() > 0;
    }

    /**
     * TINYINT(1) 经 Connector/J 会映射成 Boolean，直接 String.valueOf 得到 true/false，
     * 与库内 1/0 的比较永远不成立。这里统一归一成 1/0，null 保持 null 表示未标注。
     */
    private static String plain(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue() ? "1" : "0";
        }
        String text = String.valueOf(value).trim();
        if ("true".equalsIgnoreCase(text)) {
            return "1";
        }
        if ("false".equalsIgnoreCase(text)) {
            return "0";
        }
        return text.isEmpty() ? null : text;
    }

    /** 用站点坐标重算直线距离，坐标缺失或越界返回 -1。 */
    private int distanceFromStation(Double centerLng, Double centerLat, Map<String, Object> row) {
        Object lng = row.get("longitude");
        Object lat = row.get("latitude");
        if (lng == null || lat == null) {
            return -1;
        }
        try {
            double value = GeoMath.metersBetween(centerLng, centerLat,
                    Double.valueOf(String.valueOf(lng)), Double.valueOf(String.valueOf(lat)));
            return value < 0 ? -1 : (int) Math.round(value);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** 二次过滤：直线距离超过 500 米的站外候选不作为符合条件结果返回。 */
    private List<Map<String, Object>> filterWithinRadius(List<Map<String, Object>> pois, Double centerLng, Double centerLat) {
        List<Map<String, Object>> kept = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> poi : pois) {
            int meters = distanceFromStation(centerLng, centerLat, poi);
            poi.put("straightLineMeters", Integer.valueOf(meters));
            if (meters >= 0 && meters <= FIXED_RADIUS) {
                kept.add(poi);
            }
        }
        return kept;
    }
    /** 站内/站外标注与配图。库内按字段判定；高德 POI 只能给疑似判定，需人工确认。 */
    private void attachScopeAndMedia(List<Map<String, Object>> inStation, List<Map<String, Object>> verifiedOutside,
                                     List<Map<String, Object>> unknownScope, List<Map<String, Object>> pending,
                                     List<Map<String, Object>> outside) {
        List<Map<String, Object>> facilityRows = new ArrayList<Map<String, Object>>();
        facilityRows.addAll(inStation);
        facilityRows.addAll(verifiedOutside);
        facilityRows.addAll(unknownScope);
        facilityRows.addAll(pending);
        List<String> keys = new ArrayList<String>();
        for (Map<String, Object> item : facilityRows) {
            String key = "FACILITY:" + item.get("facility_id");
            item.put("targetKey", key);
            keys.add(key);
            String scope = "UNKNOWN";
            String basis = "库内未标注是否站内，需要人工确认";
            String flag = plain(item.get("in_station"));
            if ("1".equals(flag)) {
                scope = "IN_STATION";
                basis = "库内标注为站内设施";
            } else if ("0".equals(flag)) {
                scope = "OUTSIDE_STATION";
                basis = "库内标注为站外设施";
            }
            item.put("locationScope", scope);
            item.put("scopeLabel", scopeLabel(scope));
            item.put("scopeBasis", basis);
            item.put("hasCoordinate", Boolean.valueOf(item.get("longitude") != null));
        }
        for (Map<String, Object> poi : outside) {
            String key = "AMAP:" + poi.get("amapId");
            poi.put("targetKey", key);
            keys.add(key);
            String haystack = String.valueOf(poi.get("name")) + " " + String.valueOf(poi.get("address"));
            String scope = "OUTSIDE_STATION";
            String basis = "高德兴趣点位于站外建筑或道路";
            if (haystack.contains("站台") || haystack.contains("站厅") || haystack.contains("付费区")) {
                scope = "SUSPECTED_IN_STATION";
                basis = "名称或地址含站内关键词，需人工确认";
            }
            poi.put("locationScope", scope);
            poi.put("scopeLabel", scopeLabel(scope));
            poi.put("scopeBasis", basis);
        }
        applyTags(facilityRows);
        applyNavigation(facilityRows);
        Map<String, List<Map<String, Object>>> media = mediaService.listForKeys(keys);
        for (Map<String, Object> item : facilityRows) {
            item.put("media", enrich(media.get(item.get("targetKey"))));
        }
        for (Map<String, Object> poi : outside) {
            poi.put("media", enrich(media.get(poi.get("targetKey"))));
        }
    }

    /**
     * 导航资格。站内设施即使有坐标，也不代表乘客能沿着地图线走到厕所，
     * 因此只有现场核实过的入口才给精准导航；模拟坐标一律不可导航。
     */
    static String facilityEligibility(Map<String, Object> row) {
        Object configured = row.get("nav_eligibility");
        if (configured != null && !String.valueOf(configured).trim().isEmpty()) {
            return String.valueOf(configured).trim().toUpperCase();
        }
        if (row.get("target_id") == null) {
            return "NOT_NAVIGABLE";
        }
        boolean verified = isTrue(row.get("target_verified"));
        String precision = row.get("precision_level") == null
                ? "" : String.valueOf(row.get("precision_level")).trim().toUpperCase();
        if (!verified || "SIMULATED".equals(precision) || precision.isEmpty()) {
            return "NOT_NAVIGABLE";
        }
        return "VERIFIED_ENTRANCE";
    }

    private static boolean isTrue(Object value) {
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue();
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        String text = value == null ? "" : String.valueOf(value).trim();
        return "1".equals(text) || "true".equalsIgnoreCase(text);
    }

    private void applyNavigation(List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            String eligibility = facilityEligibility(row);
            row.put("navEligibility", eligibility);
            row.put("navigationReady", Boolean.valueOf("VERIFIED_ENTRANCE".equals(eligibility)));
        }
    }

    /** 设施标签：只认库内明确字段与后台录入的标签，不从名称文本猜性别。 */
    private void applyTags(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }
        List<Long> ids = new ArrayList<Long>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("facility_id");
            if (id != null) {
                ids.add(Long.valueOf(String.valueOf(id)));
            }
        }
        Map<Long, Set<String>> manual = tagService.manualTagsFor(ids);
        for (Map<String, Object> row : rows) {
            Long id = Long.valueOf(String.valueOf(row.get("facility_id")));
            Set<String> derived = FacilityTagService.deriveFromColumns(row);
            row.putAll(FacilityTagService.summarize(row, derived, manual.get(id)));
        }
    }

    private List<Map<String, Object>> enrich(List<Map<String, Object>> list) {
        if (list == null) {
            return new ArrayList<Map<String, Object>>();
        }
        attributionService.enrichBatch(list);
        return list;
    }

    /** 历史候选没有坐标，只能在列表里作为线索显示。 */
    private void attachCandidateScope(List<Map<String, Object>> candidates) {
        if (candidates.isEmpty()) {
            return;
        }
        List<String> keys = new ArrayList<String>();
        for (Map<String, Object> item : candidates) {
            String type = String.valueOf(item.get("candidate_type"));
            String scope;
            if ("STATION_TOILET".equals(type) || "MOTHER_BABY_ROOM".equals(type)) {
                scope = "IN_STATION";
            } else if (type.startsWith("OUTSIDE_")) {
                scope = "OUTSIDE_STATION";
            } else {
                scope = "UNKNOWN";
            }
            String key = "CANDIDATE:" + item.get("candidate_code");
            keys.add(key);
            item.put("targetKey", key);
            item.put("locationScope", scope);
            item.put("scopeLabel", scopeLabel(scope));
            item.put("scopeBasis", "历史资料类型 " + type + "，未实地核实");
            item.put("hasCoordinate", Boolean.FALSE);
            item.put("straightLineMeters", Integer.valueOf(-1));
            item.put("navEligibility", "NOT_NAVIGABLE");
            item.put("navigationReady", Boolean.FALSE);
        }
        Map<String, List<Map<String, Object>>> media = mediaService.listForKeys(keys);
        for (Map<String, Object> item : candidates) {
            item.put("media", enrich(media.get(item.get("targetKey"))));
        }
    }

    private static String scopeLabel(String scope) {
        if ("IN_STATION".equals(scope)) {
            return "站内";
        }
        if ("OUTSIDE_STATION".equals(scope)) {
            return "站外";
        }
        if ("SUSPECTED_IN_STATION".equals(scope)) {
            return "疑似站内（待确认）";
        }
        return "待确认";
    }

    private Map<String, Object> buildCounts(List<Map<String, Object>> inStation, List<Map<String, Object>> verifiedOutside,
                                           List<Map<String, Object>> unknownScope, List<Map<String, Object>> pending,
                                           List<Map<String, Object>> candidates, List<Map<String, Object>> outside,
                                           int excluded) {
        Map<String, Object> counts = new LinkedHashMap<String, Object>();
        counts.put("inStation", inStation.size());
        counts.put("verifiedOutside", verifiedOutside.size());
        counts.put("unknownScope", unknownScope.size());
        counts.put("pending", pending.size());
        counts.put("historicalCandidates", candidates.size());
        counts.put("outside", outside.size());
        counts.put("outsideExcludedBeyondRadius", excluded);
        return counts;
    }
}