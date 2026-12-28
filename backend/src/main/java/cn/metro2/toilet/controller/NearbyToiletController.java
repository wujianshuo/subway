package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.NearbyToiletService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class NearbyToiletController {
    private final NearbyToiletService nearbyToiletService;

    public NearbyToiletController(NearbyToiletService nearbyToiletService) {
        this.nearbyToiletService = nearbyToiletService;
    }

    /**
     * 站点周边厕所。检索半径由服务层固定 500 米，radius 参数仅为兼容旧调用保留，
     * 传入其他值不会放大范围，响应中的 radiusMeters 始终为 500。
     */
    @GetMapping("/stations/{stationId}/nearby-toilets")
    public ResponseEntity<Map<String, Object>> nearby(
            @PathVariable long stationId,
            @RequestParam(value = "radius", required = false) Integer radius) {
        try {
            return ResponseEntity.ok(nearbyToiletService.nearby(stationId, radius));
        } catch (NearbyToiletService.StationNotFoundException ex) {
            return ResponseEntity.status(404).body(error("STATION_NOT_FOUND", ex.getMessage()));
        } catch (NearbyToiletService.StationCoordinateMissingException ex) {
            return ResponseEntity.status(409).body(error("STATION_COORDINATE_MISSING", ex.getMessage()));
        }
    }

    private Map<String, Object> error(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("error", code);
        body.put("message", message);
        return body;
    }
}