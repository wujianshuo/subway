package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.ToiletMediaService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 厕所配图接口：后台上传与审核，乘客端只读取已审核通过的图片。 */
@RestController
@RequestMapping("/api/v1")
public class ToiletMediaController {
    private final ToiletMediaService mediaService;

    public ToiletMediaController(ToiletMediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping(value = "/admin/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> upload(
            @RequestParam("targetKey") String targetKey,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "caption", required = false) String caption,
            @RequestParam(value = "sourceNote", required = false) String sourceNote) {
        return guard(() -> mediaService.upload(targetKey, file, caption, sourceNote));
    }

    @GetMapping("/admin/media")
    public ResponseEntity<Map<String, Object>> list(@RequestParam("targetKey") String targetKey) {
        return guard(() -> {
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("items", mediaService.list(targetKey, true));
            return body;
        });
    }

    @PostMapping("/admin/media/{assetId}/approve")
    public ResponseEntity<Map<String, Object>> approve(@PathVariable long assetId,
                                                      @RequestBody(required = false) Map<String, String> body) {
        String reviewer = body == null || body.get("reviewer") == null ? "admin" : body.get("reviewer");
        return guard(() -> mediaService.approve(assetId, reviewer));
    }

    /** 乘客端取图：未通过审核的图片返回 403。 */
    @GetMapping("/media/{assetId}")
    public ResponseEntity<byte[]> image(@PathVariable long assetId) {
        String[] type = new String[]{"image/jpeg"};
        try {
            byte[] bytes = mediaService.readContent(assetId, false, type);
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(type[0])).body(bytes);
        } catch (ToiletMediaService.MediaException ex) {
            return ResponseEntity.status(ex.getStatus()).build();
        }
    }

    private ResponseEntity<Map<String, Object>> guard(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (ToiletMediaService.MediaException ex) {
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("error", ex.getCode());
            body.put("message", ex.getMessage());
            return ResponseEntity.status(ex.getStatus()).body(body);
        }
    }
}