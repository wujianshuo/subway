package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.ToiletGuidanceService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 厕所指引文案接口。 */
@RestController
@RequestMapping("/api/v1/ai")
public class ToiletGuidanceController {
    private final ToiletGuidanceService guidanceService;

    public ToiletGuidanceController(ToiletGuidanceService guidanceService) {
        this.guidanceService = guidanceService;
    }

    @PostMapping("/guidance")
    public Map<String, Object> guidance(@RequestBody Map<String, Object> payload) {
        return guidanceService.guide(payload);
    }
}