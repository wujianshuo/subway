package cn.metro2.toilet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据来源许可治理：未获许可的候选数据不得进入乘客端接口。 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DataGovernanceIT extends BaseWebIT {
    private Long stationId;
    private Long restrictedSourceId;
    private Long allowedSourceId;

    @BeforeEach
    void prepare() {
        ensureAccount("it_gov_admin", "SUPER_ADMIN", "ItGov2026pwd", false);
        stationId = jdbcTemplate.queryForObject("SELECT id FROM metro_station ORDER BY station_order LIMIT 1", Long.class);
        restrictedSourceId = upsertSource("IT_GOV_RESTRICTED", "本地研究预览来源",
                "LOCAL_REFERENCE_PREVIEW", "NOT_FOR_REDISTRIBUTION");
        allowedSourceId = upsertSource("IT_GOV_ALLOWED", "已核准公开展示来源", "ALLOWED", "ALLOWED");
        upsertCandidate("IT-GOV-R-1", restrictedSourceId, "未获许可候选厕所");
        upsertCandidate("IT-GOV-A-1", allowedSourceId, "已获许可候选厕所");
        clearSession();
    }

    private Long upsertSource(String code, String name, String display, String redistribution) {
        jdbcTemplate.update("INSERT INTO data_source (source_code, source_name, source_type, source_url, access_method, "
                        + "permission_status, reuse_license, enabled, auto_collect_allowed, storage_allowed, "
                        + "display_allowed, redistribution_allowed, attribution_requirement) "
                        + "VALUES (?,?,'REFERENCE','https://example.invalid/it','MANUAL_REFERENCE','PENDING_REVIEW',"
                        + " '集成测试专用来源',0,'NOT_ALLOWED',?,?,?,'注明测试来源') "
                        + "ON DUPLICATE KEY UPDATE display_allowed=VALUES(display_allowed), "
                        + "redistribution_allowed=VALUES(redistribution_allowed), license_review_evidence=NULL",
                code, name, display, display, redistribution);
        return jdbcTemplate.queryForObject("SELECT id FROM data_source WHERE source_code = ?", Long.class, code);
    }

    private void upsertCandidate(String code, Long sourceId, String name) {
        jdbcTemplate.update("INSERT INTO facility_source_candidate (candidate_code, station_id, candidate_type, "
                        + "candidate_name, location_desc, source_id, source_document_date, source_pdf_page_index, "
                        + "source_legend, verification_status, current_status, is_navigation_eligible) "
                        + "VALUES (?,?, 'STATION_TOILET', ?, '集成测试位置描述', ?, '2025-01', 3, '测试图例', "
                        + " 'PENDING_FIELD_VERIFICATION', 'HISTORICAL_REFERENCE', 0) "
                        + "ON DUPLICATE KEY UPDATE candidate_name=VALUES(candidate_name), source_id=VALUES(source_id)",
                code, stationId, name, sourceId);
    }

    @Test
    void 乘客端候选接口只返回已获展示许可的记录() {
        ResponseEntity<String> response = getAnonymous("/api/v1/stations/" + stationId + "/facility-candidates");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        List<Map<String, Object>> items = jdbcTemplate.queryForList(
                "SELECT c.candidate_code FROM facility_source_candidate c JOIN data_source ds ON ds.id = c.source_id "
                        + "WHERE c.station_id = ? AND ds.display_allowed = 'ALLOWED'", stationId);
        assertTrue(response.getBody().contains("IT_GOV_ALLOWED") || response.getBody().contains("已获许可候选厕所"),
                raw(response.getBody()));
        assertFalse(raw(response.getBody()).contains("未获许可候选厕所"), "未获许可的候选不得出现在公开接口");
        assertFalse(items.isEmpty());
    }

    @Test
    void 公开接口返回的候选不含导航坐标也不标记为可导航() {
        String body = raw(getAnonymous("/api/v1/stations/" + stationId + "/facility-candidates").getBody());
        assertFalse(body.contains("longitude"), "候选数据不应带坐标字段");
        assertFalse(body.contains("latitude"), "候选数据不应带坐标字段");
    }

    @Test
    void 后台可以查看受限候选并说明限制原因() {
        login("it_gov_admin", "ItGov2026pwd");
        ResponseEntity<String> admin = get("/api/v1/admin/stations/" + stationId
                + "/facility-candidates?includeRestricted=true");
        assertEquals(HttpStatus.OK, admin.getStatusCode());
        assertTrue(raw(admin.getBody()).contains("未获许可候选厕所"), raw(admin.getBody()));
        String access = raw(getAnonymous("/api/v1/stations/" + stationId + "/facility-candidates/access").getBody());
        assertTrue(access.contains("restricted"), access);
    }

    @Test
    void 缺少核验依据时不能启用来源() {
        login("it_gov_admin", "ItGov2026pwd");
        ResponseEntity<String> blocked = put("/api/v1/admin/data-sources/" + restrictedSourceId,
                "{\"permissionStatus\":\"APPROVED\",\"enabled\":true}");
        assertEquals(HttpStatus.BAD_REQUEST, blocked.getStatusCode());
        assertTrue(raw(blocked.getBody()).contains("核验依据"), raw(blocked.getBody()));
    }

    @Test
    void 许可状态未确认时不能启用来源() {
        login("it_gov_admin", "ItGov2026pwd");
        ResponseEntity<String> blocked = put("/api/v1/admin/data-sources/" + restrictedSourceId,
                "{\"enabled\":true,\"licenseReviewEvidence\":\"https://example.invalid/license\"}");
        assertEquals(HttpStatus.BAD_REQUEST, blocked.getStatusCode());
        assertTrue(raw(blocked.getBody()).contains("APPROVED"), raw(blocked.getBody()));
    }

    @Test
    void 非法许可取值被拒绝() {
        login("it_gov_admin", "ItGov2026pwd");
        assertEquals(HttpStatus.BAD_REQUEST, put("/api/v1/admin/data-sources/" + allowedSourceId,
                "{\"displayAllowed\":\"YES_SURE\"}").getStatusCode());
    }

    @Test
    void 许可核验记录核验人和依据() {
        login("it_gov_admin", "ItGov2026pwd");
        ResponseEntity<String> response = post("/api/v1/admin/data-sources/" + restrictedSourceId + "/license-review",
                "{\"evidence\":\"2026-12-24 人工核对官网乘客服务页截图\"}");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT license_reviewed_by, license_review_evidence, "
                + "last_checked_at FROM data_source WHERE id = ?", restrictedSourceId);
        assertTrue(String.valueOf(row.get("license_reviewed_by")).startsWith("it_gov_admin("), String.valueOf(row));
        assertEquals(false, row.get("last_checked_at") == null);
    }

    @Test
    void 未登录不能修改数据来源() {
        assertEquals(HttpStatus.UNAUTHORIZED, put("/api/v1/admin/data-sources/" + allowedSourceId,
                "{\"notes\":\"越权\"}").getStatusCode());
    }
}
