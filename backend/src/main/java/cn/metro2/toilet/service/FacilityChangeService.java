package cn.metro2.toilet.service;

import cn.metro2.toilet.security.CurrentAdmin;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/**
 * 设施变更审批。修改和停用先进入待审核队列，由发布审核员决定是否生效。
 * 变更前后快照写入 facility_change_history，复用已有表而不新建审批表。
 */
@Service
public class FacilityChangeService {
    /** 允许通过变更申请修改的字段。坐标和发布状态不在此列，坐标走导航目标管理。 */
    private static final Set<String> EDITABLE_FIELDS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "facility_name", "facility_type", "in_station", "paid_area_status", "floor_desc", "exit_no",
            "location_desc", "has_mother_baby", "male_facility_desc", "female_facility_desc",
            "mother_baby_location_desc", "has_accessible_facility", "accessible_location_desc",
            "operating_status", "open_time_desc", "nav_target_note")));

    private static final Map<String, String> FIELD_LABELS = new LinkedHashMap<String, String>();
    static {
        FIELD_LABELS.put("facility_name", "设施名称");
        FIELD_LABELS.put("facility_type", "设施类型");
        FIELD_LABELS.put("in_station", "是否站内");
        FIELD_LABELS.put("paid_area_status", "付费区状态");
        FIELD_LABELS.put("floor_desc", "楼层");
        FIELD_LABELS.put("exit_no", "最近出口");
        FIELD_LABELS.put("location_desc", "具体位置");
        FIELD_LABELS.put("has_mother_baby", "母婴室");
        FIELD_LABELS.put("male_facility_desc", "男厕设施");
        FIELD_LABELS.put("female_facility_desc", "女厕设施");
        FIELD_LABELS.put("mother_baby_location_desc", "母婴室位置");
        FIELD_LABELS.put("has_accessible_facility", "无障碍设施");
        FIELD_LABELS.put("accessible_location_desc", "无障碍设施位置");
        FIELD_LABELS.put("operating_status", "开放状态");
        FIELD_LABELS.put("open_time_desc", "开放时间");
        FIELD_LABELS.put("nav_target_note", "导航提示");
    }

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public FacilityChangeService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> listFacilities(String status, Long stationId, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<Object>();
        if (status != null && !status.trim().isEmpty()) {
            where.append(" AND f.status = ? ");
            args.add(status.trim().toUpperCase());
        }
        if (stationId != null) {
            where.append(" AND f.station_id = ? ");
            args.add(stationId);
        }
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM metro_facility f" + where, Integer.class, args.toArray());
        String sql = "SELECT f.id, f.facility_code AS facilityCode, f.facility_name AS facilityName, "
                + "f.facility_type AS facilityType, f.status, f.verification_status AS verificationStatus, "
                + "f.operating_status AS operatingStatus, f.location_desc AS locationDesc, "
                + "f.last_verified_at AS lastVerifiedAt, f.verified_by AS verifiedBy, "
                + "s.station_name AS stationName, ds.source_name AS sourceName, "
                + "ds.display_allowed AS sourceDisplayAllowed "
                + "FROM metro_facility f JOIN metro_station s ON s.id = f.station_id "
                + "LEFT JOIN data_source ds ON ds.id = f.source_id" + where
                + " ORDER BY f.station_id, f.id LIMIT ? OFFSET ?";
        args.add(safeSize);
        args.add(safePage * safeSize);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", jdbcTemplate.queryForList(sql, args.toArray()));
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    public Map<String, Object> facilityDetail(long facilityId) {
        Map<String, Object> facility = loadFacility(facilityId);
        Map<String, Object> result = new LinkedHashMap<String, Object>(facility);
        result.put("navigationTargets", jdbcTemplate.queryForList(
                "SELECT id, target_type AS targetType, target_name AS targetName, longitude, latitude, "
                        + "coordinate_system AS coordinateSystem, precision_level AS precisionLevel, verified, "
                        + "verification_note AS verificationNote FROM facility_navigation_target "
                        + "WHERE facility_id = ? ORDER BY id", facilityId));
        result.put("routes", jdbcTemplate.queryForList(
                "SELECT id, route_name AS routeName, route_type AS routeType, start_point_desc AS startPointDesc, "
                        + "end_point_desc AS endPointDesc, route_status AS routeStatus, verified_at AS verifiedAt "
                        + "FROM facility_route WHERE facility_id = ? ORDER BY id", facilityId));
        result.put("changes", jdbcTemplate.queryForList(
                "SELECT id, change_type AS changeType, review_status AS reviewStatus, applicant, reviewed_by AS reviewedBy, "
                        + "reviewed_at AS reviewedAt, applied_at AS appliedAt, review_note AS reviewNote, created_at AS createdAt "
                        + "FROM facility_change_history WHERE facility_id = ? ORDER BY id DESC LIMIT 50", facilityId));
        return result;
    }

    @Transactional
    public Map<String, Object> createChangeRequest(long facilityId, String changeType, Map<String, Object> proposal,
                                                   String reason) {
        String applicant = CurrentAdmin.require().identity();
        String type = changeType == null ? "" : changeType.trim().toUpperCase();
        Map<String, Object> current = loadFacility(facilityId);
        if (isBlank(reason) || reason.trim().length() > 1000) {
            throw badRequest("变更理由必填，且不超过1000字");
        }
        Map<String, Object> before = new LinkedHashMap<String, Object>();
        Map<String, Object> after = new LinkedHashMap<String, Object>();
        if ("UPDATE_REQUEST".equals(type)) {
            if (proposal == null || proposal.isEmpty()) {
                throw badRequest("没有需要变更的字段");
            }
            List<String> unknown = new ArrayList<String>();
            for (String key : proposal.keySet()) {
                if (!EDITABLE_FIELDS.contains(key)) {
                    unknown.add(key);
                }
            }
            if (!unknown.isEmpty()) {
                throw badRequest("以下字段不允许通过变更申请修改：" + String.join("、", unknown));
            }
            for (Map.Entry<String, Object> entry : proposal.entrySet()) {
                before.put(entry.getKey(), normalise(current.get(entry.getKey())));
                after.put(entry.getKey(), normaliseValue(entry.getValue()));
            }
            if (before.equals(after)) {
                throw badRequest("提交内容与当前信息一致，无需变更");
            }
        } else if ("DEACTIVATE_REQUEST".equals(type)) {
            if ("INACTIVE".equals(String.valueOf(current.get("status")))) {
                throw badRequest("该设施已处于停用状态");
            }
            after.put("status", "INACTIVE");
            after.put("deactivate_reason", reason.trim());
            before.put("status", current.get("status"));
        } else if ("REACTIVATE_REQUEST".equals(type)) {
            if (!"INACTIVE".equals(String.valueOf(current.get("status")))) {
                throw badRequest("该设施当前未停用");
            }
            after.put("status", "ACTIVE");
            before.put("status", current.get("status"));
        } else {
            throw badRequest("changeType 仅支持 UPDATE_REQUEST、DEACTIVATE_REQUEST、REACTIVATE_REQUEST");
        }
        jdbcTemplate.update(
                "INSERT INTO facility_change_history (facility_id, station_id, source_id, change_type, before_json, "
                        + "after_json, review_status, applicant, request_reason) VALUES (?,?,?,?,?,?, 'PENDING', ?, ?)",
                facilityId, current.get("station_id"), current.get("source_id"), type, toJson(before), toJson(after),
                applicant, reason.trim());
        Long changeId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("changeId", changeId);
        result.put("changeType", type);
        result.put("reviewStatus", "PENDING");
        result.put("diff", buildDiff(before, after));
        result.put("applicant", applicant);
        return result;
    }

    public Map<String, Object> listChanges(String reviewStatus, Long stationId, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<Object>();
        if (!isBlank(reviewStatus)) {
            where.append(" AND h.review_status = ? ");
            args.add(reviewStatus.trim().toUpperCase());
        }
        if (stationId != null) {
            where.append(" AND h.station_id = ? ");
            args.add(stationId);
        }
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_change_history h" + where, Integer.class, args.toArray());
        String sql = "SELECT h.id, h.facility_id AS facilityId, h.station_id AS stationId, h.change_type AS changeType, "
                + "h.review_status AS reviewStatus, h.applicant, h.reviewed_by AS reviewedBy, h.reviewed_at AS reviewedAt, "
                + "h.applied_at AS appliedAt, h.review_note AS reviewNote, h.request_reason AS requestReason, h.created_at AS createdAt, "
                + "f.facility_name AS facilityName, s.station_name AS stationName "
                + "FROM facility_change_history h JOIN metro_facility f ON f.id = h.facility_id "
                + "LEFT JOIN metro_station s ON s.id = h.station_id" + where + " ORDER BY h.id DESC LIMIT ? OFFSET ?";
        args.add(safeSize);
        args.add(safePage * safeSize);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", jdbcTemplate.queryForList(sql, args.toArray()));
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    public Map<String, Object> changeDetail(long changeId) {
        Map<String, Object> change = loadChange(changeId);
        Map<String, Object> before = parseJson(change.get("before_json"));
        Map<String, Object> after = parseJson(change.get("after_json"));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", change.get("id"));
        result.put("facilityId", change.get("facility_id"));
        result.put("changeType", change.get("change_type"));
        result.put("reviewStatus", change.get("review_status"));
        result.put("applicant", change.get("applicant"));
        result.put("reviewedBy", change.get("reviewed_by"));
        result.put("reviewedAt", change.get("reviewed_at"));
        result.put("appliedAt", change.get("applied_at"));
        result.put("reviewNote", change.get("review_note"));
        result.put("requestReason", change.get("request_reason"));
        result.put("createdAt", change.get("created_at"));
        result.put("diff", buildDiff(before, after));
        return result;
    }

    @Transactional
    public Map<String, Object> approveChange(long changeId, String note) {
        String reviewer = CurrentAdmin.require().identity();
        Map<String, Object> change = loadChange(changeId);
        if (!"PENDING".equals(String.valueOf(change.get("review_status")))) {
            throw badRequest("该变更申请已处理，不能重复审批");
        }
        long facilityId = ((Number) change.get("facility_id")).longValue();
        Map<String, Object> current = loadFacility(facilityId);
        String type = String.valueOf(change.get("change_type"));
        Map<String, Object> after = parseJson(change.get("after_json"));
        if ("UPDATE_REQUEST".equals(type)) {
            applyUpdates(facilityId, after, current);
        } else if ("DEACTIVATE_REQUEST".equals(type)) {
            validateSourceDisplayAllowed(current);
            jdbcTemplate.update("UPDATE metro_facility SET status='INACTIVE', deactivated_at=NOW(), "
                    + "deactivate_reason=?, updated_at=NOW() WHERE id=?",
                    after.get("deactivate_reason"), facilityId);
        } else if ("REACTIVATE_REQUEST".equals(type)) {
            if (isBlank(note)) {
                throw badRequest("恢复展示必须填写本次重新实地核实的说明");
            }
            validateSourceDisplayAllowed(current);
            jdbcTemplate.update("UPDATE metro_facility SET status='ACTIVE', verification_status='VERIFIED', "
                    + "last_verified_at=NOW(), verified_by=?, deactivated_at=NULL, deactivate_reason=NULL, "
                    + "updated_at=NOW() WHERE id=?", reviewer, facilityId);
        }
        jdbcTemplate.update("UPDATE facility_change_history SET review_status='APPROVED', reviewed_by=?, "
                + "reviewed_at=NOW(), applied_at=NOW(), review_note=? WHERE id=?", reviewer,
                isBlank(note) ? change.get("review_note") : note.trim(), changeId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("changeId", changeId);
        result.put("reviewStatus", "APPROVED");
        result.put("reviewedBy", reviewer);
        result.put("diff", buildDiff(parseJson(change.get("before_json")), after));
        return result;
    }

    @Transactional
    public Map<String, Object> rejectChange(long changeId, String reason) {
        String reviewer = CurrentAdmin.require().identity();
        Map<String, Object> change = loadChange(changeId);
        if (!"PENDING".equals(String.valueOf(change.get("review_status")))) {
            throw badRequest("该变更申请已处理，不能重复审批");
        }
        if (isBlank(reason) || reason.trim().length() > 1000) {
            throw badRequest("驳回必须填写原因，且不超过1000字");
        }
        jdbcTemplate.update("UPDATE facility_change_history SET review_status='REJECTED', reviewed_by=?, "
                + "reviewed_at=NOW(), review_note=? WHERE id=?", reviewer, reason.trim(), changeId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("changeId", changeId);
        result.put("reviewStatus", "REJECTED");
        result.put("reviewedBy", reviewer);
        return result;
    }

    private void applyUpdates(long facilityId, Map<String, Object> after, Map<String, Object> current) {
        validateSourceDisplayAllowed(current);
        List<String> sets = new ArrayList<String>();
        List<Object> args = new ArrayList<Object>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            if (!EDITABLE_FIELDS.contains(entry.getKey())) {
                continue;
            }
            sets.add(entry.getKey() + "=?");
            args.add(entry.getValue());
        }
        if (sets.isEmpty()) {
            throw badRequest("变更内容中没有可落库的字段");
        }
        // 正式数据被修改后必须重新核实，避免带着旧核实结论继续展示。
        sets.add("verification_status='PENDING'");
        sets.add("last_verified_at=NULL");
        sets.add("updated_at=NOW()");
        args.add(facilityId);
        jdbcTemplate.update("UPDATE metro_facility SET " + String.join(", ", sets) + " WHERE id=?", args.toArray());
    }

    /** 来源未获展示授权时不允许发布或维持公开展示。 */
    private void validateSourceDisplayAllowed(Map<String, Object> facility) {
        Object sourceId = facility.get("source_id");
        if (sourceId == null) {
            throw badRequest("该设施没有关联数据来源，请先补齐来源后再发布");
        }
        String displayAllowed = jdbcTemplate.queryForObject(
                "SELECT display_allowed FROM data_source WHERE id = ?", String.class, sourceId);
        if (!"ALLOWED".equals(displayAllowed)) {
            throw badRequest("该设施来源尚未确认允许对外展示（当前 display_allowed=" + displayAllowed
                    + "）。请先在数据来源管理中完成许可核验，或改用实地调查来源重新建档。");
        }
    }

    private List<Map<String, Object>> buildDiff(Map<String, Object> before, Map<String, Object> after) {
        List<Map<String, Object>> diff = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            String key = entry.getKey();
            Object oldValue = before.get(key);
            Object newValue = entry.getValue();
            if (oldValue == null ? newValue == null : oldValue.equals(newValue)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("field", key);
            item.put("label", FIELD_LABELS.get(key) == null ? key : FIELD_LABELS.get(key));
            item.put("before", oldValue);
            item.put("after", newValue);
            diff.add(item);
        }
        return diff;
    }

    private Map<String, Object> loadFacility(long facilityId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM metro_facility WHERE id = ?", facilityId);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设施不存在");
        }
    }

    private Map<String, Object> loadChange(long changeId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM facility_change_history WHERE id = ?", changeId);
        } catch (org.springframework.dao.EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "变更申请不存在");
        }
    }

    private static Object normalise(Object value) {
        return value instanceof java.math.BigDecimal ? ((java.math.BigDecimal) value).toPlainString() : value;
    }

    private static Object normaliseValue(Object value) {
        if (value instanceof Boolean) {
            return Boolean.TRUE.equals(value) ? 1 : 0;
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJson(Object value) {
        if (value == null || String.valueOf(value).trim().isEmpty()) {
            return new LinkedHashMap<String, Object>();
        }
        try {
            return objectMapper.readValue(String.valueOf(value), LinkedHashMap.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("变更快照解析失败", exception);
        }
    }

    private String toJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("变更快照序列化失败", exception);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
