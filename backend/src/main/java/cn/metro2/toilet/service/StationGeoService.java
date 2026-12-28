package cn.metro2.toilet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 站点坐标地理编码：结果标记为 GCJ02 且仍需人工复核，不当作官方核实坐标。 */
@Service
public class StationGeoService {
    private static final Logger log = LoggerFactory.getLogger(StationGeoService.class);
    private static final String GEO_STATUS = "GEOCODED_UNVERIFIED";

    private final JdbcTemplate jdbcTemplate;
    private final AmapWebServiceClient amapClient;

    public StationGeoService(JdbcTemplate jdbcTemplate, AmapWebServiceClient amapClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.amapClient = amapClient;
    }

    public Map<String, Object> geocodeStations(boolean apply) {
        if (!amapClient.isConfigured()) {
            throw new IllegalStateException("缺少高德 Web服务 Key：请设置环境变量 AMAP_WEB_SERVICE_KEY 后重启后端。");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select id, station_code, station_name, station_order, longitude, latitude, coordinate_system"
                        + " from metro_station order by station_order");
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date());
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        int resolved = 0;
        int stored = 0;
        int failed = 0;
        for (Map<String, Object> row : rows) {
            String name = String.valueOf(row.get("station_name"));
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("stationId", row.get("id"));
            item.put("stationCode", row.get("station_code"));
            item.put("stationName", name);
            try {
                AmapWebServiceClient.GeoPoint point = amapClient.resolveStation(name);
                if (point == null) {
                    item.put("state", "NOT_FOUND");
                    failed++;
                } else {
                    resolved++;
                    item.put("state", apply ? "STORED" : "PREVIEW");
                    item.put("longitude", point.longitude);
                    item.put("latitude", point.latitude);
                    item.put("matchedName", point.matchedName);
                    item.put("formattedAddress", point.formattedAddress);
                    item.put("coordinateSystem", "GCJ02");
                    if (apply) {
                        stored += jdbcTemplate.update(
                                "update metro_station set longitude = ?, latitude = ?, coordinate_system = 'GCJ02',"
                                        + " data_status = ?, source_note = ? where id = ?",
                                point.longitude, point.latitude, GEO_STATUS,
                                "高德POI解析，待人工复核（" + stamp + "）", row.get("id"));
                    }
                }
            } catch (RuntimeException ex) {
                item.put("state", "ERROR");
                item.put("message", ex.getMessage());
                failed++;
            }
            items.add(item);
        }
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("apply", apply);
        summary.put("totalStations", rows.size());
        summary.put("resolved", resolved);
        summary.put("failed", failed);
        summary.put("rowsUpdated", stored);
        summary.put("coordinateSystem", "GCJ02");
        summary.put("dataStatusAfterApply", GEO_STATUS);
        summary.put("warning", "坐标来自高德POI，仅用于地图展示与周边检索；不代表官方核实站位，不得据此声称厕所位置已核实。");
        summary.put("items", items);
        log.info("站点地理编码 mode={} 命中={}/{} 写入={}", apply ? "apply" : "dry-run", resolved, rows.size(), stored);
        return summary;
    }
    /**
     * 接收前端高德 JS API 解析出的站点坐标并入库。
     *
     * <p>只接受广州范围内的 GCJ02 坐标；写入后站点状态为 GEOCODED_UNVERIFIED，仍需人工复核。
     */
    public Map<String, Object> saveCoordinates(List<Map<String, Object>> items, String provider) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items 不能为空。");
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date());
        String from = provider == null || provider.trim().isEmpty() ? "AMAP_JS_API_BROWSER" : provider.trim();
        List<String> rejected = new ArrayList<String>();
        int stored = 0;
        for (Map<String, Object> item : items) {
            Object idValue = item.get("stationId");
            if (!(idValue instanceof Number)) {
                rejected.add("存在缺少 stationId 的条目。");
                continue;
            }
            long stationId = ((Number) idValue).longValue();
            BigDecimal longitude = toDecimal(item.get("longitude"));
            BigDecimal latitude = toDecimal(item.get("latitude"));
            if (longitude == null || latitude == null) {
                rejected.add("站点 " + stationId + " 坐标为空。");
                continue;
            }
            if (longitude.doubleValue() < 112.8D || longitude.doubleValue() > 113.9D
                    || latitude.doubleValue() < 22.6D || latitude.doubleValue() > 23.9D) {
                rejected.add("站点 " + stationId + " 坐标超出广州范围：" + longitude + "," + latitude);
                continue;
            }
            int rows = jdbcTemplate.update(
                    "update metro_station set longitude = ?, latitude = ?, coordinate_system = 'GCJ02',"
                            + " data_status = ?, source_note = ? where id = ?",
                    longitude, latitude, GEO_STATUS, from + " 解析，待人工复核（" + stamp + "）", stationId);
            if (rows == 0) {
                rejected.add("站点 " + stationId + " 不存在。");
            } else {
                stored++;
            }
        }
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("provider", from);
        summary.put("requested", items.size());
        summary.put("stored", stored);
        summary.put("rejected", rejected);
        summary.put("coordinateSystem", "GCJ02");
        summary.put("dataStatus", GEO_STATUS);
        summary.put("warning", "坐标由高德解析、非官方核实；仅用于地图展示与周边检索，不作为站内厕所的导航目标。");
        log.info("站点坐标入库 provider={} 请求={} 写入={} 拒绝={}", from, items.size(), stored, rejected.size());
        return summary;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
