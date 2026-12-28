package cn.metro2.toilet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 设施变更审批、站内路线、照片隐私和乘客纠错闭环。 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FacilityWorkflowIT extends BaseWebIT {
    private Long stationId;
    private Long allowedSourceId;
    private String suffix;

    @BeforeEach
    void prepare() {
        suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        ensureAccount("it_flow_admin", "SUPER_ADMIN", "ItFlow2026pwd", false);
        ensureAccount("it_flow_reviewer", "DATA_REVIEWER", "ItFlowRev2026", false);
        stationId = jdbcTemplate.queryForObject("SELECT id FROM metro_station ORDER BY station_order LIMIT 1", Long.class);
        jdbcTemplate.update("INSERT INTO data_source (source_code, source_name, source_type, access_method, "
                        + "permission_status, enabled, auto_collect_allowed, storage_allowed, display_allowed, "
                        + "redistribution_allowed) VALUES (?,?, 'FIELD_SURVEY', 'MANUAL_FIELD_SURVEY', 'APPROVED', 1, "
                        + " 'NOT_ALLOWED', 'ALLOWED', 'ALLOWED', 'ALLOWED') "
                        + "ON DUPLICATE KEY UPDATE permission_status='APPROVED', display_allowed='ALLOWED'",
                "IT_FLOW_" + suffix, "集成测试实地调查来源");
        allowedSourceId = jdbcTemplate.queryForObject("SELECT id FROM data_source WHERE source_code = ?",
                Long.class, "IT_FLOW_" + suffix);
        clearSession();
    }

    private Long newFacility(String name, String locationDesc, String status, String verification) {
        String code = "IT-FAC-" + suffix + "-" + name.hashCode();
        jdbcTemplate.update("DELETE FROM facility_route_step WHERE route_id IN (SELECT id FROM facility_route "
                + "WHERE facility_id IN (SELECT id FROM metro_facility WHERE facility_code = ?))", code);
        jdbcTemplate.update("DELETE FROM facility_route WHERE facility_id IN (SELECT id FROM metro_facility "
                + "WHERE facility_code = ?)", code);
        jdbcTemplate.update("DELETE FROM facility_change_history WHERE facility_id IN (SELECT id FROM metro_facility "
                + "WHERE facility_code = ?)", code);
        jdbcTemplate.update("DELETE FROM metro_facility WHERE facility_code = ?", code);
        jdbcTemplate.update("INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                        + "paid_area_status, location_desc, operating_status, verification_status, source_id, status) "
                        + "VALUES (?,?,'站厅厕所','TOILET','IN',?, 'OPEN',?,?, 'ACTIVE')",
                code, stationId, locationDesc, verification, allowedSourceId);
        return jdbcTemplate.queryForObject("SELECT id FROM metro_facility WHERE facility_code = ?", Long.class, code);
    }

    @Test
    void 变更申请必须有理由且能查看前后对比() {
        Long facilityId = newFacility("diff", "站厅层A端", "ACTIVE", "VERIFIED");
        login("it_flow_admin", "ItFlow2026pwd");
        assertEquals(HttpStatus.BAD_REQUEST, post("/api/v1/admin/facilities/" + facilityId + "/change-requests",
                "{\"changeType\":\"UPDATE_REQUEST\",\"proposal\":{\"operating_status\":\"CLOSED\"},\"reason\":\"\"}")
                .getStatusCode());
        ResponseEntity<String> created = post("/api/v1/admin/facilities/" + facilityId + "/change-requests",
                "{\"changeType\":\"UPDATE_REQUEST\",\"proposal\":{\"operating_status\":\"CLOSED\","
                        + "\"location_desc\":\"站厅层B端\"},\"reason\":\"现场改造后位置变化\"}");
        assertEquals(HttpStatus.OK, created.getStatusCode());
        long changeId = idOf(created.getBody(), "changeId");
        ResponseEntity<String> detail = get("/api/v1/admin/facility-changes/" + changeId);
        assertTrue(raw(detail.getBody()).contains("开放状态"), raw(detail.getBody()));
        assertTrue(raw(detail.getBody()).contains("CLOSED"), raw(detail.getBody()));
        assertEquals("PENDING", field(created.getBody(), "reviewStatus"));
    }

    @Test
    void 未审批的变更不会改动正式数据审批后需重新核实() {
        Long facilityId = newFacility("apply", "站厅层A端", "ACTIVE", "VERIFIED");
        login("it_flow_admin", "ItFlow2026pwd");
        long changeId = idOf(post("/api/v1/admin/facilities/" + facilityId + "/change-requests",
                "{\"changeType\":\"UPDATE_REQUEST\",\"proposal\":{\"location_desc\":\"站厅层B端\"},"
                        + "\"reason\":\"现场复核位置修正\"}").getBody(), "changeId");
        assertEquals("站厅层A端", jdbcTemplate.queryForObject("SELECT location_desc FROM metro_facility WHERE id = ?",
                String.class, facilityId));
        assertEquals(HttpStatus.BAD_REQUEST, post("/api/v1/admin/facility-changes/" + changeId + "/reject",
                "{\"note\":\"\"}").getStatusCode());
        assertEquals(HttpStatus.OK, post("/api/v1/admin/facility-changes/" + changeId + "/approve",
                "{\"note\":\"已核对现场照片\"}").getStatusCode());
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT location_desc, verification_status FROM metro_facility WHERE id = ?",
                facilityId);
        assertEquals("站厅层B端", row.get("location_desc"));
        // 正式数据被改过，核实状态必须回到待核实，不能继续挂着“已核实”对外展示。
        assertEquals("PENDING", row.get("verification_status"));
        assertEquals("APPROVED", jdbcTemplate.queryForObject("SELECT review_status FROM facility_change_history WHERE id = ?",
                String.class, changeId));
    }

    @Test
    void 审核员不能审批变更() {
        Long facilityId = newFacility("deny", "站厅层A端", "ACTIVE", "VERIFIED");
        login("it_flow_admin", "ItFlow2026pwd");
        long changeId = idOf(post("/api/v1/admin/facilities/" + facilityId + "/change-requests",
                "{\"changeType\":\"DEACTIVATE_REQUEST\",\"reason\":\"现场已封闭\"}").getBody(), "changeId");
        clearSession();
        login("it_flow_reviewer", "ItFlowRev2026");
        assertEquals(HttpStatus.FORBIDDEN, post("/api/v1/admin/facility-changes/" + changeId + "/approve",
                "{\"note\":\"越权尝试\"}").getStatusCode());
    }

    @Test
    void 路线至少两个步骤才能发布() {
        Long facilityId = newFacility("route", "站厅层A端", "ACTIVE", "VERIFIED");
        login("it_flow_admin", "ItFlow2026pwd");
        long routeId = idOf(post("/api/v1/admin/facilities/" + facilityId + "/routes",
                "{\"routeName\":\"B口到站厅厕所\",\"routeType\":\"IN_STATION\","
                        + "\"startPointDesc\":\"昌岗站B出入口\"}").getBody(), "routeId");
        assertEquals(HttpStatus.BAD_REQUEST, post("/api/v1/admin/routes/" + routeId + "/publish", "{}").getStatusCode());
        post("/api/v1/admin/routes/" + routeId + "/steps",
                "{\"instruction\":\"进闸后直行20米\",\"direction\":\"STRAIGHT\",\"floorDesc\":\"站厅\"}");
        post("/api/v1/admin/routes/" + routeId + "/steps",
                "{\"instruction\":\"右转到达厕所\",\"direction\":\"RIGHT\"}");
        ResponseEntity<String> published = post("/api/v1/admin/routes/" + routeId + "/publish", "{}");
        assertEquals(HttpStatus.OK, published.getStatusCode());
        assertEquals("PUBLISHED", field(published.getBody(), "routeStatus"));
    }

    @Test
    void 照片上传会清理EXIF且隐私审核前不对乘客端开放() {
        Long facilityId = newFacility("photo", "站厅层A端", "ACTIVE", "VERIFIED");
        login("it_flow_admin", "ItFlow2026pwd");
        long routeId = idOf(post("/api/v1/admin/facilities/" + facilityId + "/routes",
                "{\"routeName\":\"A口到站台厕所\",\"routeType\":\"IN_STATION\","
                        + "\"startPointDesc\":\"A出入口\"}").getBody(), "routeId");
        ResponseEntity<String> uploaded = uploadJpeg(facilityId, routeId);
        assertEquals(HttpStatus.OK, uploaded.getStatusCode());
        String assetCode = field(uploaded.getBody(), "assetCode");
        long assetId = idOf(uploaded.getBody(), "assetId");
        assertEquals("1", jsonNumber(uploaded.getBody(), "exifSegmentsRemoved"));
        Map<String, Object> stored = jdbcTemplate.queryForMap("SELECT file_hash, exif_removed, privacy_review_status "
                + "FROM media_asset WHERE asset_code = ?", assetCode);
        // 后台预览接口：未通过隐私审核也能看到图，匿名访问必须被拒绝。
        ResponseEntity<byte[]> adminPreview = rest.exchange(
                "/api/v1/admin/photo-assets/" + assetId + "/preview",
                HttpMethod.GET, new HttpEntity<String>(sessionHeadersForPreview()), byte[].class);
        assertEquals(HttpStatus.OK, adminPreview.getStatusCode());
        assertTrue(adminPreview.getBody() != null && adminPreview.getBody().length > 0);
        assertEquals(HttpStatus.UNAUTHORIZED, rest.exchange(
                "/api/v1/admin/photo-assets/" + assetId + "/preview",
                HttpMethod.GET, HttpEntity.EMPTY, byte[].class).getStatusCode());

        Object exif = stored.get("exif_removed");
        assertTrue(Boolean.TRUE.equals(exif)
                || (exif instanceof Number && ((Number) exif).intValue() == 1),
                "库中应记录已清理EXIF，实际=" + exif);
        assertEquals("PENDING", stored.get("privacy_review_status"));
        assertNotNull(stored.get("file_hash"));

        post("/api/v1/admin/routes/" + routeId + "/steps",
                "{\"instruction\":\"下楼到站台\",\"direction\":\"DOWN\",\"mediaAssetId\":" + assetId + "}");
        post("/api/v1/admin/routes/" + routeId + "/steps", "{\"instruction\":\"左转到达厕所\"}");
        assertEquals(HttpStatus.BAD_REQUEST, post("/api/v1/admin/routes/" + routeId + "/publish", "{}").getStatusCode());

        assertEquals(HttpStatus.OK, post("/api/v1/admin/photo-assets/" + assetId + "/privacy-review",
                "{\"decision\":\"APPROVED\",\"note\":\"画面内无人脸和车牌\"}").getStatusCode());
        assertEquals(HttpStatus.OK, post("/api/v1/admin/routes/" + routeId + "/publish", "{}").getStatusCode());

        String publicRoute = raw(getAnonymous("/api/v1/facilities/" + facilityId + "/routes").getBody());
        assertTrue(publicRoute.contains(assetCode), "已审核照片应对乘客端可见: " + publicRoute);

        post("/api/v1/admin/photo-assets/" + assetId + "/privacy-review",
                "{\"decision\":\"REJECTED\",\"note\":\"画面出现乘客正面\"}");
        String afterReject = raw(getAnonymous("/api/v1/facilities/" + facilityId + "/routes").getBody());
        assertFalse(afterReject.contains(assetCode), "隐私审核驳回后不应再输出该照片");
        assertEquals(HttpStatus.NOT_FOUND, getAnonymous("/api/v1/photo-assets/" + assetCode).getStatusCode());
    }

    @Test
    void 没有核实坐标的设施不会出现在地图接口() {
        Long facilityId = newFacility("nomap", "站厅层A端", "ACTIVE", "VERIFIED");
        String body = raw(getAnonymous("/api/v1/facilities/map").getBody());
        assertFalse(body.contains(String.valueOf(facilityId)), "无核实导航目标的设施不应进入地图接口");
        String detail = raw(getAnonymous("/api/v1/facilities/" + facilityId).getBody());
        assertTrue(detail.contains("NO_VERIFIED_TARGET"), detail);
        assertFalse(detail.contains("\"navigationReady\":true"));
    }

    @Test
    void 反馈提交进入审核队列且不改动正式数据() {
        Long facilityId = newFacility("fb", "站厅层A端", "ACTIVE", "VERIFIED");
        ResponseEntity<String> submitted = postAnonymous("/api/v1/feedback",
                "{\"feedbackType\":\"CLOSED\",\"facilityId\":" + facilityId
                        + ",\"content\":\"现场看到该厕所被围挡关闭\"}");
        assertEquals(HttpStatus.OK, submitted.getStatusCode());
        long feedbackId = idOf(submitted.getBody(), "feedbackId");
        assertEquals("站厅层A端", jdbcTemplate.queryForObject("SELECT location_desc FROM metro_facility WHERE id = ?",
                String.class, facilityId));
        login("it_flow_admin", "ItFlow2026pwd");
        List<Map<String, Object>> pending = jdbcTemplate.queryForList(
                "SELECT id FROM user_feedback WHERE id = ? AND review_status='PENDING'", feedbackId);
        assertEquals(1, pending.size());
        assertEquals(HttpStatus.OK, post("/api/v1/admin/feedback/" + feedbackId + "/decision",
                "{\"decision\":\"ACCEPTED\",\"note\":\"已确认关闭，转变更申请\"}").getStatusCode());
        assertEquals("it_flow_admin(SUPER_ADMIN)",
                jdbcTemplate.queryForObject("SELECT handled_by FROM user_feedback WHERE id = ?", String.class, feedbackId));
    }

    @Test
    void 未知状态的设施字段不会显示为无() {
        Long facilityId = newFacility("unknown", "站厅层A端", "ACTIVE", "VERIFIED");
        String detail = raw(getAnonymous("/api/v1/facilities/" + facilityId).getBody());
        assertTrue(detail.contains("\"hasMotherBaby\":null"), "未核实的母婴室应为 null，实际: " + detail);
    }


    private org.springframework.http.HttpHeaders sessionHeadersForPreview() {
        org.springframework.http.HttpHeaders merged = new org.springframework.http.HttpHeaders();
        merged.putAll(session());
        return merged;
    }
    private ResponseEntity<String> uploadJpeg(Long facilityId, Long routeId) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF); out.write(0xD8);
        byte[] exif = "Exif\0\0GPS_LAT:23.12;MAKE:TESTPHONE".getBytes();
        int length = exif.length + 2;
        out.write(0xFF); out.write(0xE1); out.write((length >> 8) & 0xFF); out.write(length & 0xFF);
        out.write(exif, 0, exif.length);
        out.write(0xFF); out.write(0xD9);
        final byte[] bytes = out.toByteArray();
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return "field-photo.jpg";
            }
        };
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<String, Object>();
        form.add("file", resource);
        form.add("facilityId", String.valueOf(facilityId));
        form.add("routeId", String.valueOf(routeId));
        form.add("sourceNote", "集成测试现场照片");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.putAll(session());
        headers.set("X-CSRF-Token", csrf());
        return rest.exchange("/api/v1/admin/photo-assets", HttpMethod.POST, new HttpEntity<MultiValueMap<String, Object>>(form, headers), String.class);
    }
}
