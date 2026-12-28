package cn.metro2.toilet;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标签维护接口。标签决定乘客端筛选结果，因此需要发布权限、只接受白名单取值，
 * 未核实的设施不能因为挂了标签就被当成已确认。
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FacilityTagIT extends BaseWebIT {
    private static final String CODE = "IT-TAG-1";

    private Long facilityId;
    private Long stationId;
    private BigDecimal originalLng;
    private BigDecimal originalLat;

    @AfterEach
    void restore() {
        jdbcTemplate.update("DELETE FROM facility_tag WHERE facility_id = ?", facilityId);
        jdbcTemplate.update("DELETE FROM metro_facility WHERE id = ?", facilityId);
        jdbcTemplate.update("UPDATE metro_station SET longitude = ?, latitude = ? WHERE id = ?",
                originalLng, originalLat, stationId);
    }



    @BeforeEach
    void prepare() {
        ensureAccount("it_tag_admin", "SUPER_ADMIN", "ItTag2026pwd", false);
        ensureAccount("it_tag_editor", "DATA_ADMIN", "ItTag2026ed", false);
        jdbcTemplate.update("DELETE FROM facility_tag WHERE facility_id IN "
                + " (SELECT id FROM metro_facility WHERE facility_code = ?)", CODE);
        jdbcTemplate.update("DELETE FROM metro_facility WHERE facility_code = ?", CODE);
        Map<String, Object> station = jdbcTemplate.queryForMap(
                "SELECT id, longitude, latitude FROM metro_station WHERE station_code = ?", "GZ2-013");
        stationId = ((Number) station.get("id")).longValue();
        originalLng = (BigDecimal) station.get("longitude");
        originalLat = (BigDecimal) station.get("latitude");
        if (originalLng == null || originalLat == null) {
            jdbcTemplate.update("UPDATE metro_station SET longitude = ?, latitude = ?, coordinate_system = ? "
                            + "WHERE id = ?",
                    BigDecimal.valueOf(113.264183), BigDecimal.valueOf(23.125419), "GCJ02", stationId);
        }
        jdbcTemplate.update("INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                        + "in_station, paid_area_status, location_desc, operating_status, verification_status, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                CODE, stationId, "站厅母婴阅读角（名称含母婴，不作为标签依据）", "STATION_TOILET",
                Integer.valueOf(1), "UNKNOWN", "站厅", "UNKNOWN", "VERIFIED", "ACTIVE");
        facilityId = jdbcTemplate.queryForObject("SELECT id FROM metro_facility WHERE facility_code = ?",
                Long.class, CODE);
        clearSession();
    }

    @Test
    void 未登录不能读取标签() {
        assertEquals(HttpStatus.UNAUTHORIZED, getAnonymous("/api/v1/admin/facilities/" + facilityId + "/tags").getStatusCode());
    }

    @Test
    void 数据管理员没有发布权限不能改标签() {
        login("it_tag_editor", "ItTag2026ed");
        assertEquals(HttpStatus.FORBIDDEN, put("/api/v1/admin/facilities/" + facilityId + "/tags",
                "{\"tags\":[\"MALE_TOILET\"],\"note\":\"越权尝试\"}").getStatusCode());
    }

    @Test
    void 拒绝白名单外的标签() {
        login("it_tag_admin", "ItTag2026pwd");
        ResponseEntity<String> response = put("/api/v1/admin/facilities/" + facilityId + "/tags",
                "{\"tags\":[\"UNISEX\"],\"note\":\"历史归类\"}");
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void 录入标签后乘客端筛选可见() {
        login("it_tag_admin", "ItTag2026pwd");
        ResponseEntity<String> saved = put("/api/v1/admin/facilities/" + facilityId + "/tags",
                "{\"tags\":[\"FEMALE_TOILET\",\"BABY_CARE_ROOM\"],\"note\":\"现场核实：站厅西侧为女厕并配母婴室\"}");
        assertEquals(HttpStatus.OK, saved.getStatusCode());
        assertTrue(saved.getBody() != null && saved.getBody().contains("FEMALE_TOILET"));
        String nearby = raw(getAnonymous("/api/v1/stations/" + stationId + "/nearby-toilets").getBody());
        assertTrue(nearby.contains("FEMALE_TOILET"), "周边接口应带出人工标签");
        assertTrue(nearby.contains(Q + "tagsConfirmed" + Q + ":true"), "已核实设施的标签应标记为已确认");
        ResponseEntity<String> cleared = put("/api/v1/admin/facilities/" + facilityId + "/tags",
                "{\"tags\":[],\"note\":\"撤销误录标签\"}");
        assertEquals(HttpStatus.OK, cleared.getStatusCode());
        String again = raw(getAnonymous("/api/v1/stations/" + stationId + "/nearby-toilets").getBody());
        assertTrue(again.contains(Q + "tagsConfirmed" + Q + ":false"), "清空标签后应回到待核实");
    }

    @Test
    void 名称里的关键词不会被当成标签() {
        login("it_tag_admin", "ItTag2026pwd");
        String nearby = raw(getAnonymous("/api/v1/stations/" + stationId + "/nearby-toilets").getBody());
        assertTrue(nearby.contains(CODE), "用例设施应出现在周边接口里");
        assertFalse(nearby.contains("BABY_CARE_ROOM"),
                "名称里写了母婴，但字段与后台都没有标注，不得自动产生母婴室标签");
    }
}