package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.FacilityCandidateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class FacilityCandidateController {
    private final FacilityCandidateService candidateService;

    public FacilityCandidateController(FacilityCandidateService candidateService) {
        this.candidateService = candidateService;
    }

    /** 历史资料候选接口；结果仅供人工核实，不提供导航目标坐标。 */
    @GetMapping("/stations/{stationId}/facility-candidates")
    public List<Map<String, Object>> listCandidates(@PathVariable long stationId) {
        return candidateService.listByStation(stationId);
    }
}
