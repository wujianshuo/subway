package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.AdminAuditService;
import cn.metro2.toilet.service.FacilityRouteService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 后台站内路线编辑、预览与发布。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminRouteController {
    private final FacilityRouteService routeService;
    private final AdminAccessGuard guard;
    private final AdminAuditService auditService;

    public AdminRouteController(FacilityRouteService routeService, AdminAccessGuard guard,
                                AdminAuditService auditService) {
        this.routeService = routeService;
        this.guard = guard;
        this.auditService = auditService;
    }

    @GetMapping("/facilities/{facilityId}/routes")
    public List<Map<String, Object>> list(@PathVariable long facilityId) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        return routeService.listRoutes(facilityId);
    }

    @PostMapping("/facilities/{facilityId}/routes")
    public Map<String, Object> create(@PathVariable long facilityId,
                                      @RequestBody FacilityRouteService.RouteRequest request) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.createRoute(facilityId, request);
        auditService.record("ROUTE_CREATE", "FACILITY_ROUTE", result.get("routeId"), "SUCCESS",
                "设施=" + facilityId + "，起点=" + request.getStartPointDesc());
        return result;
    }

    @PutMapping("/routes/{routeId}")
    public Map<String, Object> update(@PathVariable long routeId,
                                      @RequestBody FacilityRouteService.RouteRequest request) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.updateRoute(routeId, request);
        auditService.record("ROUTE_UPDATE", "FACILITY_ROUTE", routeId, "SUCCESS", null);
        return result;
    }

    @PostMapping("/routes/{routeId}/steps")
    public Map<String, Object> addStep(@PathVariable long routeId,
                                       @RequestBody FacilityRouteService.StepRequest request) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.addStep(routeId, request);
        auditService.record("ROUTE_STEP_ADD", "FACILITY_ROUTE", routeId, "SUCCESS",
                "步骤=" + result.get("stepOrder") + "，说明=" + request.getInstruction());
        return result;
    }

    @PutMapping("/routes/{routeId}/steps/{stepId}")
    public Map<String, Object> updateStep(@PathVariable long routeId, @PathVariable long stepId,
                                          @RequestBody FacilityRouteService.StepRequest request) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.updateStep(routeId, stepId, request);
        auditService.record("ROUTE_STEP_UPDATE", "FACILITY_ROUTE_STEP", stepId, "SUCCESS", null);
        return result;
    }

    @DeleteMapping("/routes/{routeId}/steps/{stepId}")
    public Map<String, Object> deleteStep(@PathVariable long routeId, @PathVariable long stepId) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        routeService.deleteStep(routeId, stepId);
        auditService.record("ROUTE_STEP_DELETE", "FACILITY_ROUTE_STEP", stepId, "SUCCESS", "路线=" + routeId);
        Map<String, Object> result = new java.util.LinkedHashMap<String, Object>();
        result.put("stepId", stepId);
        result.put("deleted", true);
        return result;
    }

    @PostMapping("/routes/{routeId}/publish")
    public Map<String, Object> publish(@PathVariable long routeId) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.publishRoute(routeId);
        auditService.record("ROUTE_PUBLISH", "FACILITY_ROUTE", routeId, "SUCCESS",
                "步骤数=" + result.get("stepCount") + "，无照片步骤=" + result.get("stepsWithoutPhoto"));
        return result;
    }

    @PostMapping("/routes/{routeId}/unpublish")
    public Map<String, Object> unpublish(@PathVariable long routeId) {
        guard.require(AdminPermission.ROUTE_MANAGE);
        Map<String, Object> result = routeService.unpublishRoute(routeId);
        auditService.record("ROUTE_UNPUBLISH", "FACILITY_ROUTE", routeId, "SUCCESS", null);
        return result;
    }
}
