package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.StationGeoService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 后台站点坐标维护接口，受 AdminTokenFilter 保护。 */
@RestController
@RequestMapping("/api/v1/admin/geo")
public class StationGeoController {
    private final StationGeoService stationGeoService;

    public StationGeoController(StationGeoService stationGeoService) {
        this.stationGeoService = stationGeoService;
    }

    /** 默认只预览不落库；body 传 {"apply": true} 才写入站点坐标。 */
    @PostMapping("/stations")
    public ResponseEntity<Map<String, Object>> geocodeStations(
            @RequestBody(required = false) Map<String, Object> body) {
        boolean apply = body != null && Boolean.TRUE.equals(body.get("apply"));
        try {
            return ResponseEntity.ok(stationGeoService.geocodeStations(apply));
        } catch (IllegalStateException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", "AMAP_KEY_MISSING");
            error.put("message", ex.getMessage());
            return ResponseEntity.status(503).body(error);
        }
    }
    /** 前端高德 JS API 采集的站点坐标入库：body = {provider, items:[{stationId,longitude,latitude}]}。 */
    @PostMapping("/stations/coordinates")
    public ResponseEntity<Map<String, Object>> saveCoordinates(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
            Object provider = body.get("provider");
            return ResponseEntity.ok(stationGeoService.saveCoordinates(items,
                    provider == null ? null : String.valueOf(provider)));
        } catch (IllegalArgumentException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", "INVALID_PAYLOAD");
            error.put("message", ex.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
}
