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
 * 站内照片路线维护。路线和步骤在后台编辑，审核发布后乘客端才可见。
 */
@Service
public class FacilityRouteService {
    private static final Set<String> ROUTE_TYPES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "IN_STATION", "TO_STATION")));
    private static final Set<String> DIRECTIONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "STRAIGHT", "LEFT", "RIGHT", "UP", "DOWN", "ARRIVE", "OTHER")));

    private final JdbcTemplate jdbcTemplate;

    public FacilityRouteService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static class RouteRequest {
        private String routeName;
        private String routeType;
        private String startPointDesc;
        private String endPointDesc;
        public RouteRequest() { }
        public String getRouteName() { return routeName; }
        public void setRouteName(String routeName) { this.routeName = routeName; }
        public String getRouteType() { return routeType; }
        public void setRouteType(String routeType) { this.routeType = routeType; }
        public String getStartPointDesc() { return startPointDesc; }
        public void setStartPointDesc(String startPointDesc) { this.startPointDesc = startPointDesc; }
        public String getEndPointDesc() { return endPointDesc; }
        public void setEndPointDesc(String endPointDesc) { this.endPointDesc = endPointDesc; }
    }

    public static class StepRequest {
        private Integer stepOrder;
        private String instruction;
        private String direction;
        private String landmark;
        private String floorDesc;
        private String distanceDesc;
        private String stepNote;
        private Long mediaAssetId;
        public StepRequest() { }
        public Integer getStepOrder() { return stepOrder; }
        public void setStepOrder(Integer stepOrder) { this.stepOrder = stepOrder; }
        public String getInstruction() { return instruction; }
        public void setInstruction(String instruction) { this.instruction = instruction; }
        public String getDirection() { return direction; }
        public void setDirection(String direction) { this.direction = direction; }
        public String getLandmark() { return landmark; }
        public void setLandmark(String landmark) { this.landmark = landmark; }
        public String getFloorDesc() { return floorDesc; }
        public void setFloorDesc(String floorDesc) { this.floorDesc = floorDesc; }
        public String getDistanceDesc() { return distanceDesc; }
        public void setDistanceDesc(String distanceDesc) { this.distanceDesc = distanceDesc; }
        public String getStepNote() { return stepNote; }
        public void setStepNote(String stepNote) { this.stepNote = stepNote; }
        public Long getMediaAssetId() { return mediaAssetId; }
        public void setMediaAssetId(Long mediaAssetId) { this.mediaAssetId = mediaAssetId; }
    }

    public List<Map<String, Object>> listRoutes(long facilityId) {
        List<Map<String, Object>> routes = jdbcTemplate.queryForList(
                "SELECT id, route_name AS routeName, route_type AS routeType, "
                        + "start_point_desc AS startPointDesc, end_point_desc AS endPointDesc, "
                        + "route_status AS routeStatus, verified_at AS verifiedAt, published_at AS publishedAt, "
                        + "created_by AS createdBy, updated_by AS updatedBy FROM facility_route "
                        + "WHERE facility_id = ? ORDER BY id", facilityId);
        for (Map<String, Object> route : routes) {
            long routeId = ((Number) route.get("id")).longValue();
            route.put("steps", listSteps(routeId));
        }
        return routes;
    }

    public List<Map<String, Object>> listSteps(long routeId) {
        return jdbcTemplate.queryForList(
                "SELECT st.id, st.step_order AS stepOrder, st.instruction, st.direction, st.landmark, "
                        + "st.floor_desc AS floorDesc, st.distance_desc AS distanceDesc, st.step_note AS stepNote, "
                        + "st.media_asset_id AS mediaAssetId, ma.asset_code AS assetCode, "
                        + "ma.privacy_review_status AS privacyStatus "
                        + "FROM facility_route_step st LEFT JOIN media_asset ma ON ma.id = st.media_asset_id "
                        + "WHERE st.route_id = ? ORDER BY st.step_order", routeId);
    }

    @Transactional
    public Map<String, Object> createRoute(long facilityId, RouteRequest request) {
        String actor = CurrentAdmin.require().identity();
        requireFacility(facilityId);
        String name = requireText(request.getRouteName(), 200, "路线名称");
        String start = requireText(request.getStartPointDesc(), 500, "起点说明");
        String type = upper(request.getRouteType(), "IN_STATION");
        if (!ROUTE_TYPES.contains(type)) {
            throw badRequest("routeType 只能是 IN_STATION 或 TO_STATION");
        }
        jdbcTemplate.update("INSERT INTO facility_route (facility_id, route_name, route_type, start_point_desc, "
                        + "end_point_desc, route_status, created_by, updated_by) VALUES (?,?,?,?,?, 'DRAFT', ?, ?)",
                facilityId, name, type, start, trimToNull(request.getEndPointDesc()), actor, actor);
        Long routeId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("routeId", routeId);
        result.put("routeStatus", "DRAFT");
        return result;
    }

    @Transactional
    public Map<String, Object> updateRoute(long routeId, RouteRequest request) {
        String actor = CurrentAdmin.require().identity();
        Map<String, Object> route = loadRoute(routeId);
        List<String> sets = new ArrayList<String>();
        List<Object> args = new ArrayList<Object>();
        if (request.getRouteName() != null) {
            sets.add("route_name=?");
            args.add(requireText(request.getRouteName(), 200, "路线名称"));
        }
        if (request.getRouteType() != null) {
            String type = request.getRouteType().trim().toUpperCase();
            if (!ROUTE_TYPES.contains(type)) {
                throw badRequest("routeType 只能是 IN_STATION 或 TO_STATION");
            }
            sets.add("route_type=?");
            args.add(type);
        }
        if (request.getStartPointDesc() != null) {
            sets.add("start_point_desc=?");
            args.add(requireText(request.getStartPointDesc(), 500, "起点说明"));
        }
        if (request.getEndPointDesc() != null) {
            sets.add("end_point_desc=?");
            args.add(trimToNull(request.getEndPointDesc()));
        }
        if (sets.isEmpty()) {
            throw badRequest("没有需要修改的内容");
        }
        sets.add("updated_by=?");
        args.add(actor);
        args.add(routeId);
        jdbcTemplate.update("UPDATE facility_route SET " + String.join(", ", sets) + " WHERE id=?", args.toArray());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("routeId", routeId);
        result.put("facilityId", route.get("facility_id"));
        return result;
    }

    @Transactional
    public Map<String, Object> addStep(long routeId, StepRequest request) {
        String actor = CurrentAdmin.require().identity();
        Map<String, Object> route = loadRoute(routeId);
        String instruction = requireText(request.getInstruction(), 1000, "步骤说明");
        Integer stepOrder = request.getStepOrder();
        if (stepOrder == null) {
            Integer max = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(MAX(step_order), 0) FROM facility_route_step WHERE route_id = ?",
                    Integer.class, routeId);
            stepOrder = (max == null ? 0 : max) + 1;
        }
        if (stepOrder < 1 || stepOrder > 50) {
            throw badRequest("步骤序号必须在1到50之间");
        }
        Integer duplicated = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM facility_route_step WHERE route_id = ? AND step_order = ?",
                Integer.class, routeId, stepOrder);
        if (duplicated != null && duplicated > 0) {
            throw badRequest("该步骤序号已存在，请调整顺序");
        }
        if (request.getMediaAssetId() != null) {
            requireMedia(request.getMediaAssetId());
        }
        jdbcTemplate.update("INSERT INTO facility_route_step (route_id, step_order, instruction, direction, landmark, "
                        + "floor_desc, distance_desc, step_note, media_asset_id) VALUES (?,?,?,?,?,?,?,?,?)",
                routeId, stepOrder, instruction, direction(request.getDirection()), trimToNull(request.getLandmark()),
                trimToNull(request.getFloorDesc()), trimToNull(request.getDistanceDesc()),
                trimToNull(request.getStepNote()), request.getMediaAssetId());
        jdbcTemplate.update("UPDATE facility_route SET updated_by=? WHERE id=?", actor, routeId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("routeId", routeId);
        result.put("facilityId", route.get("facility_id"));
        result.put("stepOrder", stepOrder);
        return result;
    }

    @Transactional
    public Map<String, Object> updateStep(long routeId, long stepId, StepRequest request) {
        Map<String, Object> step = loadStep(routeId, stepId);
        List<String> sets = new ArrayList<String>();
        List<Object> args = new ArrayList<Object>();
        if (request.getInstruction() != null) {
            sets.add("instruction=?");
            args.add(requireText(request.getInstruction(), 1000, "步骤说明"));
        }
        if (request.getDirection() != null) {
            sets.add("direction=?");
            args.add(direction(request.getDirection()));
        }
        if (request.getLandmark() != null) {
            sets.add("landmark=?");
            args.add(trimToNull(request.getLandmark()));
        }
        if (request.getFloorDesc() != null) {
            sets.add("floor_desc=?");
            args.add(trimToNull(request.getFloorDesc()));
        }
        if (request.getDistanceDesc() != null) {
            sets.add("distance_desc=?");
            args.add(trimToNull(request.getDistanceDesc()));
        }
        if (request.getStepNote() != null) {
            sets.add("step_note=?");
            args.add(trimToNull(request.getStepNote()));
        }
        if (request.getMediaAssetId() != null) {
            requireMedia(request.getMediaAssetId());
            sets.add("media_asset_id=?");
            args.add(request.getMediaAssetId());
        }
        if (request.getStepOrder() != null) {
            Integer conflict = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM facility_route_step WHERE route_id=? AND step_order=? AND id<>?",
                    Integer.class, routeId, request.getStepOrder(), stepId);
            if (conflict != null && conflict > 0) {
                throw badRequest("该步骤序号已被其他步骤占用");
            }
            sets.add("step_order=?");
            args.add(request.getStepOrder());
        }
        if (sets.isEmpty()) {
            throw badRequest("没有需要修改的内容");
        }
        args.add(stepId);
        jdbcTemplate.update("UPDATE facility_route_step SET " + String.join(", ", sets) + " WHERE id=?", args.toArray());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("stepId", stepId);
        result.put("routeId", routeId);
        return result;
    }

    @Transactional
    public void deleteStep(long routeId, long stepId) {
        loadStep(routeId, stepId);
        jdbcTemplate.update("DELETE FROM facility_route_step WHERE id=?", stepId);
    }

    @Transactional
    public Map<String, Object> publishRoute(long routeId) {
        String actor = CurrentAdmin.require().identity();
        Map<String, Object> route = loadRoute(routeId);
        if ("PUBLISHED".equals(String.valueOf(route.get("route_status")))) {
            throw badRequest("该路线已经发布");
        }
        List<Map<String, Object>> steps = listSteps(routeId);
        if (steps.size() < 2) {
            throw badRequest("站内路线至少需要2个步骤，当前只有" + steps.size() + "步");
        }
        int missingPhoto = 0;
        int pendingPhoto = 0;
        for (Map<String, Object> step : steps) {
            if (step.get("mediaAssetId") == null) {
                missingPhoto++;
            } else if (!"APPROVED".equals(String.valueOf(step.get("privacyStatus")))) {
                pendingPhoto++;
            }
        }
        if (pendingPhoto > 0) {
            throw badRequest("还有" + pendingPhoto + "个步骤的照片未通过隐私审核，暂时不能发布");
        }
        jdbcTemplate.update("UPDATE facility_route SET route_status='PUBLISHED', published_at=NOW(), "
                + "verified_at=COALESCE(verified_at, NOW()), updated_by=? WHERE id=?", actor, routeId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("routeId", routeId);
        result.put("routeStatus", "PUBLISHED");
        result.put("stepCount", steps.size());
        result.put("stepsWithoutPhoto", missingPhoto);
        result.put("note", missingPhoto > 0
                ? "已发布，但有" + missingPhoto + "个步骤没有照片，仅有文字指引" : null);
        return result;
    }

    @Transactional
    public Map<String, Object> unpublishRoute(long routeId) {
        String actor = CurrentAdmin.require().identity();
        loadRoute(routeId);
        jdbcTemplate.update("UPDATE facility_route SET route_status='DRAFT', updated_by=? WHERE id=?", actor, routeId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("routeId", routeId);
        result.put("routeStatus", "DRAFT");
        return result;
    }

    private Map<String, Object> loadRoute(long routeId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM facility_route WHERE id = ?", routeId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "路线不存在");
        }
    }

    private Map<String, Object> loadStep(long routeId, long stepId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM facility_route_step WHERE id = ? AND route_id = ?",
                    stepId, routeId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该路线下不存在此步骤");
        }
    }

    private void requireFacility(long facilityId) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM metro_facility WHERE id = ?",
                Integer.class, facilityId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设施不存在");
        }
    }

    private void requireMedia(Long mediaId) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM media_asset WHERE id = ?",
                Integer.class, mediaId);
        if (count == null || count == 0) {
            throw badRequest("关联的照片记录不存在，请先上传照片");
        }
    }

    private static String direction(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String upper = value.trim().toUpperCase();
        return DIRECTIONS.contains(upper) ? upper : "OTHER";
    }

    private static String upper(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim().toUpperCase();
    }

    private static String requireText(String value, int max, String label) {
        if (value == null || value.trim().isEmpty()) {
            throw badRequest(label + "不能为空");
        }
        if (value.trim().length() > max) {
            throw badRequest(label + "不能超过" + max + "字");
        }
        return value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
