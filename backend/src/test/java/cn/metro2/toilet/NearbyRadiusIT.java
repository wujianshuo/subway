package cn.metro2.toilet;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 500 米固定边界。半径不允许由调用方放大，超出范围的库内设施不作为符合条件的站外结果，
 * 同时返回可直接核对的直线距离。
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NearbyRadiusIT extends BaseWebIT {
    private static final double NEAR_DELTA = 0.0048D;
    private static final double FAR_DELTA = 0.0068D;
    private static final String CODE_PREFIX = "IT-RAD-%";

    private long stationId;
    private double stationLng;
    private double stationLat;

    /** 干净库里站点坐标由后台地理编码写入，不在迁移脚本内，用例自带坐标并在结束时还原。 */
    private static final double FALLBACK_LNG = 113.264183D;
    private static final double FALLBACK_LAT = 23.125419D;
    private BigDecimal originalLng;
    private BigDecimal originalLat;

    @BeforeEach
    void prepare() {
        purge();
        Map<String, Object> station = jdbcTemplate.queryForMap(
                "SELECT id, longitude, latitude FROM metro_station WHERE station_code = ?", "GZ2-013");
        stationId = ((Number) station.get("id")).longValue();
        originalLng = (BigDecimal) station.get("longitude");
        originalLat = (BigDecimal) station.get("latitude");
        if (originalLng == null || originalLat == null) {
            jdbcTemplate.update("UPDATE metro_station SET longitude = ?, latitude = ?, coordinate_system = ? "
                            + "WHERE station_code = ?",
                    BigDecimal.valueOf(FALLBACK_LNG), BigDecimal.valueOf(FALLBACK_LAT), "GCJ02", "GZ2-013");
            stationLng = FALLBACK_LNG;
            stationLat = FALLBACK_LAT;
        } else {
            stationLng = originalLng.doubleValue();
            stationLat = originalLat.doubleValue();
        }
        facility("IT-RAD-NEAR", Integer.valueOf(0), stationLng + NEAR_DELTA, "站外五百米内厕所");
        facility("IT-RAD-FAR", Integer.valueOf(0), stationLng + FAR_DELTA, "站外超范围厕所");
        facility("IT-RAD-IN", Integer.valueOf(1), stationLng, "站台卫生间");
        facility("IT-RAD-UNKNOWN", null, stationLng, "未标注站内外的设施");
    }

    @AfterEach
    void cleanup() {
        purge();
        jdbcTemplate.update("UPDATE metro_station SET longitude = ?, latitude = ? WHERE station_code = ?",
                originalLng, originalLat, "GZ2-013");
    }

    private void purge() {
        jdbcTemplate.update("DELETE FROM facility_navigation_target WHERE facility_id IN "
                + " (SELECT id FROM metro_facility WHERE facility_code LIKE ?)", CODE_PREFIX);
        jdbcTemplate.update("DELETE FROM metro_facility WHERE facility_code LIKE ?", CODE_PREFIX);
    }

    private void facility(String code, Integer inStation, double longitude, String name) {
        jdbcTemplate.update("INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                        + "in_station, paid_area_status, location_desc, operating_status, verification_status, "
                        + "status, last_verified_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                code, Long.valueOf(stationId), name, "STATION_TOILET", inStation, "UNKNOWN",
                "集成测试位置", "OPEN", "VERIFIED", "ACTIVE");
        Long facilityId = jdbcTemplate.queryForObject(
                "SELECT id FROM metro_facility WHERE facility_code = ?", Long.class, code);
        jdbcTemplate.update("INSERT INTO facility_navigation_target (facility_id, target_type, target_name, "
                        + "longitude, latitude, coordinate_system, precision_level, verified) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                facilityId, "FACILITY", name, BigDecimal.valueOf(longitude),
                BigDecimal.valueOf(stationLat), "GCJ02", "FIELD", Integer.valueOf(1));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nearby(String query) {
        ResponseEntity<String> response = getAnonymous(
                "/api/v1/stations/" + stationId + "/nearby-toilets" + query);
        assertEquals(200, response.getStatusCodeValue());
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(response.getBody(), Map.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("响应无法解析：" + ex.getMessage(), ex);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }

    private boolean containsCode(List<Map<String, Object>> rows, String code) {
        for (Map<String, Object> row : rows) {
            if (code.equals(String.valueOf(row.get("facility_code")))) {
                return true;
            }
        }
        return false;
    }

    @Test
    void 默认检索半径为五百米() {
        Map<String, Object> body = nearby("");
        assertEquals(500, ((Number) body.get("radiusMeters")).intValue());
        assertEquals("FIXED_500", String.valueOf(body.get("radiusPolicy")));
        assertNotNull(body.get("coordinateSystem"));
    }

    @Test
    void 请求放大半径不生效() {
        Map<String, Object> body = nearby("?radius=5000");
        assertEquals(500, ((Number) body.get("radiusMeters")).intValue());
        assertTrue(String.valueOf(body.get("notices")).contains("未被采用"),
                "应提示 radius 参数未被采用，实际：" + body.get("notices"));
        assertFalse(containsCode(list(body, "verifiedOutsideFacilities"), "IT-RAD-FAR"),
                "放大半径后仍不得出现超出 500 米的设施");
    }

    @Test
    void 五百米边界按直线距离判定() {
        Map<String, Object> body = nearby("");
        List<Map<String, Object>> outside = list(body, "verifiedOutsideFacilities");
        assertTrue(containsCode(outside, "IT-RAD-NEAR"), "约 491 米的设施应保留");
        for (Map<String, Object> row : outside) {
            int meters = ((Number) row.get("straightLineMeters")).intValue();
            assertTrue(meters >= 0 && meters <= 500, "返回的站外设施必须都在 500 米内，实际 " + meters);
        }
    }

    @Test
    void 超出五百米的设施被剔除并计数() {
        Map<String, Object> body = nearby("");
        assertFalse(containsCode(list(body, "verifiedOutsideFacilities"), "IT-RAD-FAR"));
        assertFalse(containsCode(list(body, "inStationFacilities"), "IT-RAD-FAR"));
        assertTrue(((Number) body.get("facilityExcludedBeyondRadius")).intValue() >= 1,
                "应有超出范围的库内设施被记录");
    }

    @Test
    void 站内站外与未标注分别归位() {
        Map<String, Object> body = nearby("");
        assertTrue(containsCode(list(body, "inStationFacilities"), "IT-RAD-IN"));
        assertFalse(containsCode(list(body, "inStationFacilities"), "IT-RAD-NEAR"),
                "站外设施不得混进 inStationFacilities");
        assertTrue(containsCode(list(body, "unknownScopeFacilities"), "IT-RAD-UNKNOWN"));
    }

    @Test
    void 未核实设施默认不输出() {
        jdbcTemplate.update("UPDATE metro_facility SET verification_status = ? WHERE facility_code = ?",
                "PENDING", "IT-RAD-NEAR");
        Map<String, Object> body = nearby("");
        assertFalse(containsCode(list(body, "verifiedOutsideFacilities"), "IT-RAD-NEAR"));
        assertEquals(0, list(body, "pendingFacilities").size(),
                "candidates.public-display 默认为 false，待核实设施不得进入乘客端");
    }
}