package cn.metro2.toilet.service;

import cn.metro2.toilet.controller.AdminReviewController.PublishFacilityRequest;
import cn.metro2.toilet.security.CurrentAdmin;
import cn.metro2.toilet.controller.AdminReviewController.ReviewDecisionRequest;
import cn.metro2.toilet.controller.AdminReviewController.SplitFragmentRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

@Service
public class AdminReviewService {
    private static final Set<String> CREATABLE_TYPES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("TOILET", "ACCESSIBLE_TOILET", "MOTHER_BABY_ROOM", "PUBLIC_TOILET")));
    private static final Set<String> REVIEW_STATUSES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("PENDING_REVIEW", "NEEDS_SPLIT", "CLASSIFIED", "EXCLUDED", "SPLIT")));
    private static final Set<String> SPLITTABLE_STATUSES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("PENDING_REVIEW", "NEEDS_SPLIT")));

    private final JdbcTemplate jdbcTemplate;

    public AdminReviewService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> listFragments(String status, Long stationId, int page, int size) {
        if (status == null || !REVIEW_STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的审核状态");
        }
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE fr.review_status = ? ");
        List<Object> args = new ArrayList<Object>();
        args.add(status);
        if (stationId != null) {
            where.append(" AND fr.station_id = ? ");
            args.add(stationId);
        }
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM crawl_raw_fragment fr" + where, Integer.class, args.toArray());
        String sql = "SELECT fr.id, fr.raw_record_id AS rawRecordId, fr.fragment_no AS fragmentNo, "
                + "fr.raw_text AS rawText, fr.proposed_facility_type AS proposedFacilityType, "
                + "fr.review_status AS reviewStatus, fr.review_note AS reviewNote, "
                + "s.id AS stationId, s.station_code AS stationCode, s.station_name AS stationName, "
                + "ds.source_name AS sourceName, "
                + "JSON_UNQUOTE(JSON_EXTRACT(rr.raw_payload, '$.source_url')) AS sourceUrl, "
                + "JSON_UNQUOTE(JSON_EXTRACT(rr.raw_payload, '$.pdf_page_index')) AS sourcePageIndex, "
                + "JSON_UNQUOTE(JSON_EXTRACT(rr.raw_payload, '$.source_document_date')) AS sourceDocumentDate "
                + "FROM crawl_raw_fragment fr "
                + "LEFT JOIN metro_station s ON s.id = fr.station_id "
                + "JOIN crawl_raw_record rr ON rr.id = fr.raw_record_id "
                + "JOIN data_source ds ON ds.id = rr.source_id "
                + where + " ORDER BY fr.id LIMIT ? OFFSET ?";
        args.add(safeSize);
        args.add(safePage * safeSize);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(sql, args.toArray());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", records);
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    @Transactional
    public Map<String, Object> decideFragment(long fragmentId, ReviewDecisionRequest request) {
        // 审核人身份来自已登录会话，不采信请求体中的 reviewer 字段。
        String reviewer = CurrentAdmin.require().identity();
        if (request == null || isBlank(request.getAction())) {
            throw badRequest("action 必填");
        }
        Map<String, Object> fragment = lockFragment(fragmentId);
        String currentStatus = String.valueOf(fragment.get("review_status"));
        if (!"PENDING_REVIEW".equals(currentStatus) && !"NEEDS_SPLIT".equals(currentStatus)) {
            throw badRequest("该片段已处理，不能重复审核");
        }
        String action = request.getAction().trim().toUpperCase();
        if ("CREATE_FACILITY".equals(action)) {
            return createDraftFacility(fragmentId, fragment, request, reviewer);
        }
        if ("EXCLUDE".equals(action)) {
            updateFragmentDecision(fragmentId, "EXCLUDED", "UNCLASSIFIED", reviewer, request.getNote(), null);
            return result("fragmentId", fragmentId, "reviewStatus", "EXCLUDED");
        }
        if ("NEEDS_SPLIT".equals(action)) {
            updateFragmentDecision(fragmentId, "NEEDS_SPLIT", "UNCLASSIFIED", reviewer, request.getNote(), null);
            return result("fragmentId", fragmentId, "reviewStatus", "NEEDS_SPLIT");
        }
        throw badRequest("action 仅支持 CREATE_FACILITY、EXCLUDE、NEEDS_SPLIT");
    }

    private Map<String, Object> createDraftFacility(long fragmentId, Map<String, Object> fragment,
                                                      ReviewDecisionRequest request, String reviewer) {
        String type = safeUpper(request.getFacilityType());
        if (!CREATABLE_TYPES.contains(type)) {
            throw badRequest("facilityType 不支持；AED等非厕所设施应选择排除或进一步拆分");
        }
        if (isBlank(request.getFacilityName()) || isBlank(request.getLocationDesc())) {
            throw badRequest("创建候选设施时，facilityName 和 locationDesc 必填");
        }
        if (request.getFacilityName().trim().length() > 150 || request.getLocationDesc().trim().length() > 1000) {
            throw badRequest("设施名称不能超过150字，位置描述不能超过1000字");
        }
        if (request.getNote() != null && request.getNote().length() > 1000) {
            throw badRequest("审核备注不能超过1000字");
        }
        Object stationIdValue = fragment.get("station_id");
        if (stationIdValue == null) {
            throw badRequest("原始片段尚未匹配到地铁站，请先修复站点匹配关系");
        }
        Long sourceId = jdbcTemplate.queryForObject(
                "SELECT source_id FROM crawl_raw_record WHERE id = ?", Long.class, fragment.get("raw_record_id"));
        String facilityCode = "RAW-FRAG-" + fragmentId;
        jdbcTemplate.update(
                "INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                        + "in_station, paid_area_status, location_desc, operating_status, verification_status, source_id, status) "
                        + "VALUES (?, ?, ?, ?, NULL, 'UNKNOWN', ?, 'UNKNOWN', 'PENDING', ?, 'DRAFT')",
                facilityCode, stationIdValue, request.getFacilityName().trim(), type,
                request.getLocationDesc().trim(), sourceId);
        Long facilityId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        updateFragmentDecision(fragmentId, "CLASSIFIED", type, reviewer, request.getNote(), facilityId);
        return result("fragmentId", fragmentId, "facilityId", facilityId,
                "reviewStatus", "CLASSIFIED", "facilityStatus", "DRAFT", "verificationStatus", "PENDING");
    }

    @Transactional
    public Map<String, Object> splitFragment(long fragmentId, SplitFragmentRequest request) {
        // 审核人身份来自已登录会话，不采信请求体中的 reviewer 字段。
        String reviewer = CurrentAdmin.require().identity();
        if (request == null || request.getParts() == null || request.getParts().size() < 2) {
            throw badRequest("拆分至少需要2个片段");
        }
        List<String> parts = request.getParts().stream()
                .map(part -> part == null ? "" : part.trim())
                .filter(part -> !part.isEmpty())
                .collect(Collectors.<String>toList());
        if (parts.size() < 2 || parts.size() > 20 || parts.stream().anyMatch(part -> part.length() > 1500)) {
            throw badRequest("拆分内容为2至20条，且每条不能超过1500字");
        }
        if (request.getNote() != null && request.getNote().length() > 1000) {
            throw badRequest("审核备注不能超过1000字");
        }
        Map<String, Object> fragment = lockFragment(fragmentId);
        String status = String.valueOf(fragment.get("review_status"));
        if (!SPLITTABLE_STATUSES.contains(status)) {
            throw badRequest("该片段已处理，不能再次拆分");
        }
        Long rawRecordId = ((Number) fragment.get("raw_record_id")).longValue();
        Object stationId = fragment.get("station_id");
        Integer maxNo = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(fragment_no), 0) FROM crawl_raw_fragment WHERE raw_record_id = ?",
                Integer.class, rawRecordId);
        int nextNo = maxNo == null ? 1 : maxNo + 1;
        for (int i = 0; i < parts.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO crawl_raw_fragment (raw_record_id, station_id, parent_fragment_id, fragment_no, "
                            + "raw_text, proposed_facility_type, review_status) "
                            + "VALUES (?, ?, ?, ?, ?, 'UNCLASSIFIED', 'PENDING_REVIEW')",
                    rawRecordId, stationId, fragmentId, nextNo + i, parts.get(i));
        }
        updateFragmentDecision(fragmentId, "SPLIT", "UNCLASSIFIED", reviewer, request.getNote(), null);
        return result("fragmentId", fragmentId, "createdChildren", parts.size(), "reviewStatus", "SPLIT");
    }

    public List<Map<String, Object>> listDraftFacilities() {
        String sql = "SELECT f.id, f.facility_code AS facilityCode, f.facility_name AS facilityName, "
                + "f.facility_type AS facilityType, f.location_desc AS locationDesc, "
                + "f.verification_status AS verificationStatus, s.station_name AS stationName "
                + "FROM metro_facility f JOIN metro_station s ON s.id = f.station_id "
                + "WHERE f.status = 'DRAFT' ORDER BY f.created_at DESC";
        return jdbcTemplate.queryForList(sql);
    }

    @Transactional
    public Map<String, Object> publishFacility(long facilityId, PublishFacilityRequest request) {
        // 审核人身份来自已登录会话，不采信请求体中的 reviewer 字段。
        String reviewer = CurrentAdmin.require().identity();
        if (request == null || isBlank(request.getVerificationNote())
                || !Boolean.TRUE.equals(request.getConfirmedCurrent())) {
            throw badRequest("必须填写实地核实说明，并确认当前设施真实存在且位置准确");
        }
        if (request.getVerificationNote().trim().length() > 1000) {
            throw badRequest("实地核实说明不能超过1000字");
        }
        Map<String, Object> facility;
        try {
            facility = jdbcTemplate.queryForMap(
                    "SELECT f.id, f.facility_name, f.facility_type, f.location_desc, f.status, "
                            + "ds.display_allowed AS source_display_allowed "
                            + "FROM metro_facility f LEFT JOIN data_source ds ON ds.id = f.source_id "
                            + "WHERE f.id = ? FOR UPDATE", facilityId);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设施候选记录不存在");
        }
        if (!"DRAFT".equals(String.valueOf(facility.get("status")))) {
            throw badRequest("只有DRAFT状态的候选设施可以发布");
        }
        if (!"ALLOWED".equals(String.valueOf(facility.get("source_display_allowed")))) {
            throw badRequest("该设施来源尚未确认允许对外展示。请先完成 data_source.display_allowed 的许可核验，或使用已获准的独立实地调查来源重新建档。");
        }
        if (isBlank(asString(facility.get("facility_name"))) || isBlank(asString(facility.get("location_desc")))) {
            throw badRequest("设施名称和位置描述不能为空");
        }
        jdbcTemplate.update(
                "UPDATE metro_facility SET status='ACTIVE', verification_status='VERIFIED', "
                        + "verified_by=?, verification_note=?, last_verified_at=NOW(), updated_at=NOW() WHERE id=?",
                reviewer.trim(), request.getVerificationNote().trim(), facilityId);
        jdbcTemplate.update(
                "INSERT INTO facility_change_history (facility_id, source_id, change_type, before_json, after_json, "
                        + "review_status, reviewed_by, reviewed_at) "
                        + "SELECT id, source_id, 'MANUAL_VERIFIED_PUBLISH', "
                        + "JSON_OBJECT('status', 'DRAFT', 'verification_status', 'PENDING'), "
                        + "JSON_OBJECT('status', 'ACTIVE', 'verification_status', 'VERIFIED', 'verification_note', ?), "
                        + "'APPROVED', ?, NOW() FROM metro_facility WHERE id=?",
                request.getVerificationNote().trim(), reviewer.trim(), facilityId);
        return result("facilityId", facilityId, "status", "ACTIVE", "verificationStatus", "VERIFIED",
                "reviewer", reviewer.trim(), "verificationNote", request.getVerificationNote().trim());
    }

    private Map<String, Object> lockFragment(long fragmentId) {
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT id, raw_record_id, station_id, review_status FROM crawl_raw_fragment WHERE id = ? FOR UPDATE",
                    fragmentId);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "待审核片段不存在");
        }
    }

    private void updateFragmentDecision(long fragmentId, String status, String facilityType,
                                        String reviewer, String note, Long facilityId) {
        jdbcTemplate.update(
                "UPDATE crawl_raw_fragment SET review_status=?, proposed_facility_type=?, reviewed_by=?, "
                        + "reviewed_at=NOW(), review_note=?, facility_id=?, updated_at=NOW() WHERE id=?",
                status, facilityType, reviewer.trim(), note, facilityId, fragmentId);
    }

    private static Map<String, Object> result(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return map;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String safeUpper(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }
}
