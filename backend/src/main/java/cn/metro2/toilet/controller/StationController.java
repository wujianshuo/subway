package cn.metro2.toilet.controller;

import cn.metro2.toilet.dto.StationResponse;
import cn.metro2.toilet.service.StationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/v1/stations")
public class StationController {
    private final StationService stationService;
    public StationController(StationService stationService) { this.stationService = stationService; }

    @GetMapping
    public List<StationResponse> list(@RequestParam(required = false) String q) {
        String keyword = (q == null || q.trim().isEmpty()) ? null : q.trim();
        return stationService.listStations(keyword);
    }
}
