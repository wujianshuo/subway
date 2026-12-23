package cn.metro2.toilet.controller;

import cn.metro2.toilet.dto.FacilityResponse;
import cn.metro2.toilet.service.FacilityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class FacilityController {
    private final FacilityService facilityService;
    public FacilityController(FacilityService facilityService) { this.facilityService = facilityService; }

    @GetMapping("/stations/{stationId}/facilities")
    public List<FacilityResponse> listByStation(@PathVariable long stationId) {
        return facilityService.listByStation(stationId);
    }

    @GetMapping("/facilities/map")
    public List<FacilityResponse> mapTargets() { return facilityService.listMapTargets(); }
}
