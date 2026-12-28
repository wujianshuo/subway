package cn.metro2.toilet.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HealthController {
    private final String version;

    public HealthController(@Value("${app.version:0.5.1}") String version) {
        this.version = version;
    }

    @GetMapping("/api/v1/health")
    public Map<String, Object> health() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("status", "UP");
        result.put("service", "metro2-toilet-backend");
        result.put("version", version);
        result.put("dataBoundary", "只输出已核实发布的数据");
        return result;
    }
}
