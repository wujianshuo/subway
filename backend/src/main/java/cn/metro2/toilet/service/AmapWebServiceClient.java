package cn.metro2.toilet.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 高德 Web 服务客户端。
 *
 * <p>数据边界：站点坐标经地理编码后写入 metro_station 并标记为待核实；
 * 周边厕所 POI 只做请求时透传展示，不写入设施表，避免把高德结果当成完整数据集。
 * 需要的是「Web服务」类型的 Key，JS API 的 Key 调 restapi 会返回 USERKEY_PLAT_NOMATCH。
 */
@Service
public class AmapWebServiceClient {
    private static final Logger log = LoggerFactory.getLogger(AmapWebServiceClient.class);
    /** 高德 POI 分类：150500 地铁站。 */
    private static final String TYPE_METRO_STATION = "150500";
    /** 检索类目：2003 公共厕所，0601 商场/购物中心（室内厕所需进场确认）。可用 app.amap.toilet-types 覆盖。 */
    private static final String DEFAULT_TOILET_TYPES = "200300|060100";

    private final ObjectMapper mapper = new ObjectMapper();
    private final String key;
    private final String baseUrl;
    private final String city;
    private final int timeoutMillis;
    private final String toiletTypes;
    private volatile String lastError;

    public AmapWebServiceClient(
            @Value("${app.amap.web-service-key:}") String key,
            @Value("${app.amap.base-url:https://restapi.amap.com}") String baseUrl,
            @Value("${app.amap.city:广州}") String city,
            @Value("${app.amap.timeout-millis:8000}") int timeoutMillis,
            @Value("${app.amap.toilet-types:" + DEFAULT_TOILET_TYPES + "}") String toiletTypes) {
        this.key = key == null ? "" : key.trim();
        this.baseUrl = baseUrl == null || baseUrl.trim().isEmpty() ? "https://restapi.amap.com" : baseUrl.trim();
        this.city = city == null || city.trim().isEmpty() ? "广州" : city.trim();
        this.timeoutMillis = timeoutMillis <= 0 ? 8000 : timeoutMillis;
        this.toiletTypes = toiletTypes == null || toiletTypes.trim().isEmpty()
                ? DEFAULT_TOILET_TYPES : toiletTypes.trim();
    }

    public boolean isConfigured() {
        return !key.isEmpty();
    }

    /** 最近一次调用失败的原因，例如 Key 类型不匹配。 */
    public String getLastError() {
        return lastError;
    }

    /** 站点坐标解析结果，坐标系固定为 GCJ02。 */
    public static class GeoPoint {
        public final BigDecimal longitude;
        public final BigDecimal latitude;
        public final String matchedName;
        public final String formattedAddress;

        GeoPoint(BigDecimal longitude, BigDecimal latitude, String matchedName, String formattedAddress) {
            this.longitude = longitude;
            this.latitude = latitude;
            this.matchedName = matchedName;
            this.formattedAddress = formattedAddress;
        }
    }

    /** 用地铁站 POI 检索取站点坐标；比纯地理编码更贴合实际出入口位置。 */
    public GeoPoint resolveStation(String stationName) {
        JsonNode pois = request("/v5/place/text", stationName + "地铁站", TYPE_METRO_STATION, null, null, "10");
        for (JsonNode poi : pois) {
            GeoPoint point = toPoint(poi, stationName);
            if (point != null) {
                return point;
            }
        }
        JsonNode fallback = request("/v5/place/text", "广州地铁" + stationName + "站", null, null, null, "10");
        for (JsonNode poi : fallback) {
            GeoPoint point = toPoint(poi, stationName);
            if (point != null) {
                return point;
            }
        }
        return null;
    }

    /**
     * 以站点坐标为圆心检索周边厕所。
     *
     * @param radiusMeters 检索半径，调用方负责限制上限
     */
    public List<Map<String, Object>> searchNearbyToilets(BigDecimal longitude, BigDecimal latitude, int radiusMeters, int limit) {
        this.lastError = null;
        String location = longitude.toPlainString() + "," + latitude.toPlainString();
        JsonNode pois = request("/v5/place/around", toiletTypes, null, location, String.valueOf(radiusMeters),
                String.valueOf(Math.max(1, Math.min(limit, 25))));
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        for (JsonNode poi : pois) {
            String rawLocation = poi.path("location").asText("");
            String[] parts = rawLocation.split(",");
            if (parts.length != 2) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("amapId", text(poi, "id"));
            item.put("name", text(poi, "name"));
            item.put("address", text(poi, "address"));
            item.put("location", rawLocation);
            item.put("longitude", parts[0].trim());
            item.put("latitude", parts[1].trim());
            item.put("distanceMeters", text(poi, "distance"));
            item.put("typeCode", text(poi, "typecode"));
            item.put("typeName", text(poi, "type"));
            item.put("tel", text(poi, "tel"));
            item.put("coordinateSystem", "GCJ02");
            String typeCode = text(poi, "typecode");
            String kind = classify(typeCode);
            item.put("poiKind", kind);
            item.put("navEligibility", eligibility(kind));
            item.put("eligibilityLabel", eligibilityLabel(kind));
            item.put("eligibilityNote", eligibilityNote(kind));
            item.put("dataSource", "AMAP_POI");
            item.put("verified", false);
            // 高德兴趣点一律不是本系统核实过的厕所入口。市政公厕可以导航到地图标注点，
            // 商场类只能作为"楼里可能有厕所"的线索，不允许把楼宇中心点当厕所入口导航。
            item.put("navigationEligible", Boolean.valueOf("PUBLIC_TOILET".equals(kind)));
            results.add(item);
        }
        return results;
    }

    /** 导航资格四级：与 V15 迁移里的定义一致。 */
    static String eligibility(String poiKind) {
        if ("PUBLIC_TOILET".equals(poiKind)) {
            return "POI_REFERENCE_ONLY";
        }
        if ("BUILDING_TOILET".equals(poiKind)) {
            return "BUILDING_CANDIDATE";
        }
        return "NOT_NAVIGABLE";
    }

    private static String eligibilityLabel(String poiKind) {
        if ("PUBLIC_TOILET".equals(poiKind)) {
            return "第三方地图标注的公共厕所";
        }
        if ("BUILDING_TOILET".equals(poiKind)) {
            return "建筑内厕所线索";
        }
        return "无法确认是厕所";
    }

    private static String eligibilityNote(String poiKind) {
        if ("PUBLIC_TOILET".equals(poiKind)) {
            return "可导航到地图标注点，但该点位未经本项目现场核实，不等同于已确认的厕所入口。";
        }
        if ("BUILDING_TOILET".equals(poiKind)) {
            return "高德返回的是商场或公共建筑位置，楼内是否有厕所、在几层需要进场确认，不作为厕所导航目标。";
        }
        return "类目无法确认为厕所，不提供导航。";
    }

    /** 按高德类目编码归类，前端据此区分「市政公厕」和「商场内厕所」。 */
    static String classify(String typeCode) {
        if (typeCode == null) {
            return "OTHER";
        }
        if (typeCode.startsWith("2003")) {
            return "PUBLIC_TOILET";
        }
        if (typeCode.startsWith("0601")) {
            return "BUILDING_TOILET";
        }
        return "OTHER";
    }

    private String text(JsonNode node, String field) {
        String value = node.path(field).asText("");
        if ("[]".equals(value)) {
            return "";
        }
        return value;
    }

    private GeoPoint toPoint(JsonNode poi, String stationName) {
        String rawLocation = poi.path("location").asText("");
        String[] parts = rawLocation.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new GeoPoint(new BigDecimal(parts[0].trim()), new BigDecimal(parts[1].trim()),
                    poi.path("name").asText(stationName), poi.path("address").asText(""));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 把高德错误码翻译成能直接照做的动作。10009 最常见：拿「Web端(JS API)」的 Key 去调
     * restapi。同一账号下两种 Key 不能互换，必须另外新建平台类型为 Web服务 的 Key。
     */
    static String hintFor(String infocode) {
        if (infocode == null) {
            return "";
        }
        if ("10009".equals(infocode)) {
            return "。这把 Key 的平台类型不是「Web服务」，请在高德开放平台新建应用时把"
                    + "服务平台选为 Web服务，用新 Key 覆盖 AMAP_WEB_SERVICE_KEY。";
        }
        if ("10001".equals(infocode)) {
            return "。Key 无效或已删除，请核对 AMAP_WEB_SERVICE_KEY 的完整取值。";
        }
        if ("10003".equals(infocode)) {
            return "。当日调用量已达配额上限，次日恢复，或在高德控制台调整配额。";
        }
        if ("10044".equals(infocode)) {
            return "。该 Key 每日请求数超限，请降低检索频次或提高配额。";
        }
        return "";
    }

    private JsonNode request(
String path, String keywordsOrType, String types, String location, String radius, String pageSize) {
        if (!isConfigured()) {
            log.warn("未配置 app.amap.web-service-key，跳过高德 Web 服务调用。");
            return mapper.createArrayNode();
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl + path)
                .queryParam("key", key)
                .queryParam("city", city)
                .queryParam("citylimit", "true")
                .queryParam("page_size", pageSize)
                .queryParam("show_fields", "business");
        if ("/v5/place/around".equals(path)) {
            builder.queryParam("types", keywordsOrType)
                    .queryParam("location", location)
                    .queryParam("radius", radius)
                    .queryParam("sortrule", "distance");
        } else {
            builder.queryParam("keywords", keywordsOrType);
            if (types != null) {
                builder.queryParam("types", types);
            }
        }
        URI uri = builder.build().encode().toUri();
        try {
            URLConnection connection = uri.toURL().openConnection();
            connection.setConnectTimeout(timeoutMillis);
            connection.setReadTimeout(timeoutMillis);
            InputStream stream = connection.getInputStream();
            try {
                JsonNode root = mapper.readTree(new String(readAll(stream), StandardCharsets.UTF_8));
                if (!"1".equals(root.path("status").asText())) {
                    String info = root.path("info").asText("");
                    String code = root.path("infocode").asText("");
                    this.lastError = info + "（infocode " + code + "）" + hintFor(code);
                    log.error("高德 Web 服务返回异常 status={} infocode={} info={} path={}",
                            root.path("status").asText(), root.path("infocode").asText(), info, path);
                    return mapper.createArrayNode();
                }
                return root.path("pois");
            } finally {
                stream.close();
            }
        } catch (Exception ex) {
            log.error("调用高德 Web 服务失败 path={}：{}", path, ex.getMessage());
            throw new IllegalStateException("高德 Web 服务调用失败：" + ex.getMessage(), ex);
        }
    }

    private byte[] readAll(InputStream stream) throws java.io.IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }
}