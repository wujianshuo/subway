package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.FacilityDetailService;
import cn.metro2.toilet.service.StationDetailService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 乘客端站点详情、设施详情与站内路线。 */
@RestController
@RequestMapping("/api/v1")
public class PublicDetailController {
    private final StationDetailService stationDetailService;
    private final FacilityDetailService facilityDetailService;

    public PublicDetailController(StationDetailService stationDetailService,
                                  FacilityDetailService facilityDetailService) {
        this.stationDetailService = stationDetailService;
        this.facilityDetailService = facilityDetailService;
    }

    @GetMapping("/stations/{stationId}")
    public Map<String, Object> stationDetail(@PathVariable long stationId) {
        return stationDetailService.detail(stationId);
    }

    @GetMapping("/stations/{stationId}/route-order")
    public List<Map<String, Object>> stationOrder() {
        return stationDetailService.lineStations();
    }

    @GetMapping("/facilities/{facilityId}")
    public Map<String, Object> facilityDetail(@PathVariable long facilityId) {
        return facilityDetailService.detail(facilityId);
    }

    @GetMapping("/facilities/{facilityId}/routes")
    public List<Map<String, Object>> facilityRoutes(@PathVariable long facilityId) {
        return facilityDetailService.listPublishedRoutes(facilityId);
    }
}
