package cn.metro2.toilet.service;

import cn.metro2.toilet.security.CurrentAdmin;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 乘客纠错。反馈只进入审核队列，不会直接改动正式设施数据。
 */
@Service
public class FeedbackService {
    private static final Set<String> TYPES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "WRONG_LOCATION", "CLOSED", "TEMPORARY_UNAVAILABLE", "ROUTE_ERROR", "INCOMPLETE", "OTHER")));
    private static final Set<String> DECISIONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "ACCEPTED", "NEED_FIELD_SURVEY", "REJECTED", "DUPLICATED")));

    private final JdbcTemplate jdbcTemplate;

    public FeedbackService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static class FeedbackRequest {
        private Long facilityId;
        private Long stationId;
        private String feedbackType;
        private String content;
        private String contact;
        private String pageContext;
        public FeedbackRequest() { }
        public Long getFacilityId() { return facilityId; }
        public void setFacilityId(Long facilityId) { this.facilityId = facilityId; }
        public Long getStationId() { return stationId; }
        public void setStationId(Long stationId) { this.stationId = stationId; }
        public String getFeedbackType() { return feedbackType; }
        public void setFeedbackType(String feedbackType) { this.feedbackType = feedbackType; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public String getContact() { return contact; }
        public void setContact(String contact) { this.contact = contact; }
        public String getPageContext() { return pageContext; }
        public void setPageContext(String pageContext) { this.pageContext = pageContext; }
    }

    @Transactional
    public Map<String, Object> submit(FeedbackRequest request, String userAgent) {
        if (request == null) {
            throw badRequest("提交内容不能为空");
        }
        String type = request.getFeedbackType() == null ? "" : request.getFeedbackType().trim().toUpperCase();
        if (!TYPES.contains(type)) {
            throw badRequest("反馈类型无效，可选：" + String.join("、", new ArrayList<String>(TYPES)));
        }
        String content = request.getContent() == null ? "" : request.getContent().trim();
        if (content.length() < 5) {
            throw badRequest("请至少用5个字说明具体问题");
        }
        if (content.length() > 2000) {
            throw badRequest("问题描述不能超过2000字");
        }
        String contact = request.getContact() == null ? null : request.getContact().trim();
        if (contact != null && contact.isEmpty()) {
            contact = null;
        }
        if (contact != null && contact.length() > 200) {
            throw badRequest("联系方式不能超过200字");
        }
        if (request.getFacilityId() != null) {
            exists("SELECT COUNT(*) FROM metro_facility WHERE id = ?", request.getFacilityId(), "所选设施不存在");
        }
        if (request.getStationId() != null) {
            exists("SELECT COUNT(*) FROM metro_station WHERE id = ?", request.getStationId(), "所选站点不存在");
        }
        if (request.getFacilityId() == null && request.getStationId() == null) {
            throw badRequest("请选择对应的站点或设施，便于我们定位问题");
        }
        jdbcTemplate.update("INSERT INTO user_feedback (facility_id, station_id, feedback_type, content, "
                        + "contact_optional, page_context, client_info, review_status) VALUES (?,?,?,?,?,?,?, 'PENDING')",
                request.getFacilityId(), request.getStationId(), type, content, contact,
                truncate(request.getPageContext(), 300), briefClient(userAgent));
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("feedbackId", id);
        result.put("message", "已收到反馈。该内容进入人工审核队列，核实后才会更新正式信息。");
        return result;
    }

    public Map<String, Object> list(String status, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<Object>();
        if (status != null && !status.trim().isEmpty()) {
            where.append(" AND fb.review_status = ? ");
            args.add(status.trim().toUpperCase());
        }
        Integer total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_feedback fb" + where, Integer.class, args.toArray());
        String sql = "SELECT fb.id, fb.facility_id AS facilityId, fb.station_id AS stationId, "
                + "fb.feedback_type AS feedbackType, fb.content, fb.contact_optional AS contact, "
                + "fb.page_context AS pageContext, fb.client_info AS clientInfo, fb.review_status AS reviewStatus, "
                + "fb.handled_by AS handledBy, fb.handled_at AS handledAt, fb.handle_note AS handleNote, "
                + "fb.created_at AS createdAt, s.station_name AS stationName, f.facility_name AS facilityName "
                + "FROM user_feedback fb LEFT JOIN metro_station s ON s.id = fb.station_id "
                + "LEFT JOIN metro_facility f ON f.id = fb.facility_id" + where + " ORDER BY fb.id DESC LIMIT ? OFFSET ?";
        args.add(safeSize);
        args.add(safePage * safeSize);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", jdbcTemplate.queryForList(sql, args.toArray()));
        result.put("total", total == null ? 0 : total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    @Transactional
    public Map<String, Object> decide(long feedbackId, String decision, String note) {
        String handler = CurrentAdmin.require().identity();
        String action = decision == null ? "" : decision.trim().toUpperCase();
        if (!DECISIONS.contains(action)) {
            throw badRequest("处理结论无效，可选：" + String.join("、", new ArrayList<String>(DECISIONS)));
        }
        if (note == null || note.trim().length() < 2 || note.trim().length() > 1000) {
            throw badRequest("必须填写处理说明，长度2到1000字");
        }
        exists("SELECT COUNT(*) FROM user_feedback WHERE id = ?", feedbackId, "反馈记录不存在");
        jdbcTemplate.update("UPDATE user_feedback SET review_status=?, handled_by=?, handled_at=NOW(), "
                + "handle_note=? WHERE id=?", action, handler, note.trim(), feedbackId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("feedbackId", feedbackId);
        result.put("reviewStatus", action);
        result.put("handledBy", handler);
        return result;
    }

    /** 只保留浏览器大类，不记录完整 UA，减少不必要的个人信息。 */
    private static String briefClient(String userAgent) {
        if (userAgent == null) {
            return "UNKNOWN";
        }
        String ua = userAgent.toLowerCase();
        if (ua.contains("micromessenger")) {
            return "WECHAT";
        }
        if (ua.contains("iphone") || ua.contains("ipad")) {
            return "IOS";
        }
        if (ua.contains("android")) {
            return "ANDROID";
        }
        if (ua.contains("mozilla") || ua.contains("chrome")) {
            return "DESKTOP_BROWSER";
        }
        return "OTHER";
    }

    private void exists(String sql, Object id, String message) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, id);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, message);
        }
    }

    private static String truncate(String value, int limit) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= limit ? trimmed : trimmed.substring(0, limit);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
