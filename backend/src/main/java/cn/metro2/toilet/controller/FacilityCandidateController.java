package cn.metro2.toilet.controller;

import cn.metro2.toilet.security.AdminAccessGuard;
import cn.metro2.toilet.security.AdminPermission;
import cn.metro2.toilet.service.FacilityCandidateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class FacilityCandidateController {
    private final FacilityCandidateService candidateService;
    private final AdminAccessGuard guard;

    public FacilityCandidateController(FacilityCandidateService candidateService, AdminAccessGuard guard) {
        this.candidateService = candidateService;
        this.guard = guard;
    }

    /** 乘客端候选接口：只返回来源许可确认为可展示的记录，不含导航坐标。 */
    @GetMapping("/stations/{stationId}/facility-candidates")
    public List<Map<String, Object>> listCandidates(@PathVariable long stationId) {
        return candidateService.listByStation(stationId, true);
    }

    @GetMapping("/stations/{stationId}/facility-candidates/access")
    public Map<String, Object> candidateAccess(@PathVariable long stationId) {
        return candidateService.accessSummary(stationId);
    }

    /** 后台审核视图：包含未获公开许可的候选，需要登录且具备查阅权限。 */
    @GetMapping("/admin/stations/{stationId}/facility-candidates")
    public List<Map<String, Object>> listCandidatesForAdmin(@PathVariable long stationId,
            @RequestParam(defaultValue = "false") boolean includeRestricted) {
        guard.require(AdminPermission.CANDIDATE_READ);
        return candidateService.listByStation(stationId, !includeRestricted);
    }
}
