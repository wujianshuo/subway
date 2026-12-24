package cn.metro2.toilet.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站点 500 米范围厕所聚合：站内取自已发布设施与历史候选，站外实时取高德 POI。
 *
 * <p>高德 POI 不入库，避免把第三方结果当成本项目核实数据；返回体保留来源与免责说明。
 */
@Service
public class NearbyToiletService {
    private static final int DEFAULT_RADIUS = 500;
    private static final int MIN_RADIUS = 300;
    private static final int MAX_RADIUS = 5000;

    private final JdbcTemplate jdbcTemplate;
    private final AmapWebServiceClient amapClient;
    private final ToiletMediaService mediaService;
    private final MediaAttributionService attributionService;

    public NearbyToiletService(JdbcTemplate jdbcTemplate, AmapWebServiceClient amapClient,
                               ToiletMediaService mediaService, MediaAttributionService attributionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.amapClient = amapClient;
        this.mediaService = mediaService;
        this.attributionService = attributionService;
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
        int radius = requestedRadius == null ? DEFAULT_RADIUS : requestedRadius;
        if (radius < MIN_RADIUS) {
            radius = MIN_RADIUS;
        }
        if (radius > MAX_RADIUS) {
            radius = MAX_RADIUS;
        }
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

        List<Map<String, Object>> inStation = new ArrayList<Map<String, Object>>();
        inStation.addAll(jdbcTemplate.queryForList(
                "select f.id as facility_id, f.facility_code, f.facility_name, f.facility_type, f.toilet_gender, f.location_desc,"
                        + " f.in_station, f.paid_area_status, f.verification_status, nt.longitude, nt.latitude,"
                        + " nt.target_name, nt.coordinate_system, nt.verified as target_verified"
                        + " from metro_facility f left join facility_navigation_target nt on nt.facility_id = f.id"
                        + " where f.station_id = ? and f.status = 'ACTIVE' and f.verification_status = 'VERIFIED'"
                        + " order by f.id, nt.id", stationId));
        List<Map<String, Object>> candidates = jdbcTemplate.queryForList(
                "select candidate_code, candidate_name, candidate_type, location_desc, source_document_date,"
                        + " source_legend, verification_status, is_navigation_eligible"
                        + " from facility_source_candidate where station_id = ? order by id", stationId);

        List<String> notices = new ArrayList<String>();
        List<Map<String, Object>> outside;
        String outsideSource;
        if (!amapClient.isConfigured()) {
            outside = new ArrayList<Map<String, Object>>();
            outsideSource = "SKIPPED_NO_KEY";
            notices.add("后端未配置高德 Web服务 Key，站外检索交由前端高德 JS API 完成。");
        } else {
            outside = amapClient.searchNearbyToilets(longitude, latitude, radius, 25);
            String failure = amapClient.getLastError();
            if (failure != null) {
                outsideSource = "AMAP_KEY_REJECTED";
                notices.add("后端高德 Web服务 调用失败：" + failure + "。这把 Key 不是「Web服务」类型：请清空 AMAP_WEB_SERVICE_KEY 或换正确类型的 Key。本次已改由前端高德 JS API 检索。");
            } else {
                outsideSource = "AMAP_WEB_SERVICE";
            }
            notices.add("站外结果来自高德地图 POI，仅作参考，不代表完整清单；使用前请自行确认现场情况。");
        }
        notices.add("站内历史资料候选没有坐标，因此不会在地图上打点，只在列表中显示。");

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("station", station);
        result.put("radiusMeters", radius);
        result.put("center", longitude.toPlainString() + "," + latitude.toPlainString());
        result.put("coordinateSystem", station.get("coordinate_system") == null ? "GCJ02" : station.get("coordinate_system"));
        result.put("inStationFacilities", inStation);
        result.put("historicalCandidates", candidates);
        result.put("outsideAmapPois", outside);
        result.put("outsideSource", outsideSource);
        attachScopeAndMedia(inStation, "FACILITY", outside);
        attachCandidateScope(candidates);
        result.put("counts", buildCounts(inStation, candidates, outside));
        result.put("notices", notices);
        result.put("attribution", "含高德地图数据");
        return result;
    }

    /** 站内/站外标注与配图。库内数据按字段判定；高德 POI 只能给疑似判定，需人工确认。 */
    private void attachScopeAndMedia(List<Map<String, Object>> inStation, String kind,
                                    List<Map<String, Object>> outside) {
        List<String> keys = new ArrayList<String>();
        for (Map<String, Object> item : inStation) {
            String key = kind + ":" + item.get("facility_id");
            item.put("targetKey", key);
            keys.add(key);
            Object flag = item.get("in_station");
            String scope = "UNKNOWN";
            if (flag != null && "1".equals(String.valueOf(flag))) {
                scope = "IN_STATION";
            } else if (flag != null && "0".equals(String.valueOf(flag))) {
                scope = "OUTSIDE_STATION";
            }
            item.put("locationScope", scope);
            item.put("scopeLabel", scopeLabel(scope));
            item.put("scopeBasis", "库内 in_station 字段");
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
        Map<String, List<Map<String, Object>>> media = mediaService.listForKeys(keys);
        for (Map<String, Object> item : inStation) {
            List<Map<String, Object>> found = media.get(item.get("targetKey"));
            List<Map<String, Object>> list = found == null ? new ArrayList<Map<String, Object>>() : found;
            attributionService.enrichBatch(list);
            item.put("media", list);
        }
        for (Map<String, Object> poi : outside) {
            List<Map<String, Object>> found = media.get(poi.get("targetKey"));
            List<Map<String, Object>> list = found == null ? new ArrayList<Map<String, Object>>() : found;
            attributionService.enrichBatch(list);
            poi.put("media", list);
        }
    }

    private void attachCandidateScope(List<Map<String, Object>> candidates) {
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
        }
        Map<String, List<Map<String, Object>>> media = mediaService.listForKeys(keys);
        for (Map<String, Object> item : candidates) {
            List<Map<String, Object>> found = media.get(item.get("targetKey"));
            List<Map<String, Object>> list = found == null ? new ArrayList<Map<String, Object>>() : found;
            attributionService.enrichBatch(list);
            item.put("media", list);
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

    private Map<String, Object> buildCounts(List<Map<String, Object>> inStation,
                                           List<Map<String, Object>> candidates,
                                           List<Map<String, Object>> outside) {
        Map<String, Object> counts = new LinkedHashMap<String, Object>();
        counts.put("inStation", inStation.size());
        counts.put("historicalCandidates", candidates.size());
        counts.put("outside", outside.size());
        return counts;
    }
}