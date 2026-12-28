package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.CommonsImageService;
import cn.metro2.toilet.service.ToiletMediaService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Commons 自由图片检索与导入接口，受后台鉴权保护。 */
@RestController
@RequestMapping("/api/v1/admin/images")
public class CommonsImageController {
    private final CommonsImageService commonsImageService;

    public CommonsImageController(CommonsImageService commonsImageService) {
        this.commonsImageService = commonsImageService;
    }

    @GetMapping("/search")
    public ResponseEntity<Map<String, Object>> search(@RequestParam("q") String keyword) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        try {
            List<Map<String, Object>> items = commonsImageService.search(keyword);
            body.put("query", keyword);
            body.put("items", items);
            body.put("total", Integer.valueOf(items.size()));
            return ResponseEntity.ok(body);
        } catch (IOException ex) {
            body.put("error", "COMMONS_UNREACHABLE");
            body.put("message", "无法访问 Wikimedia Commons：" + ex.getMessage()
                    + "。本机需要代理时请在 deploy/.env 配置 IMAGE_PROXY_HOST 与 IMAGE_PROXY_PORT。");
            return ResponseEntity.status(502).body(body);
        }
    }

    @PostMapping("/import")
    public ResponseEntity<Map<String, Object>> importImage(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(commonsImageService.importImage(
                    body.get("targetKey"), body.get("title"), body.get("caption")));
        } catch (ToiletMediaService.MediaException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", ex.getCode());
            error.put("message", ex.getMessage());
            return ResponseEntity.status(ex.getStatus()).body(error);
        } catch (IOException ex) {
            Map<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", "IMPORT_FAILED");
            error.put("message", ex.getMessage());
            return ResponseEntity.status(502).body(error);
        }
    }
}