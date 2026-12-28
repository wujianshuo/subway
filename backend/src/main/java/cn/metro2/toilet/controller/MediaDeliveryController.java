package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.MediaService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 照片输出。只有隐私审核通过的照片才允许公开访问，
 * 未通过或未审核的一律返回 404，避免通过枚举编号看到未审核现场照片。
 */
@RestController
@RequestMapping("/api/v1/photo-assets")
public class MediaDeliveryController {
    private final MediaService mediaService;

    public MediaDeliveryController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @GetMapping("/{assetCode}")
    public ResponseEntity<byte[]> show(@PathVariable String assetCode) {
        if (assetCode == null || !assetCode.matches("^[A-Za-z0-9_-]{1,64}$")) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> asset = mediaService.findForDelivery(assetCode);
        if (asset == null || !"APPROVED".equals(String.valueOf(asset.get("privacyStatus")))) {
            return ResponseEntity.notFound().build();
        }
        byte[] content = mediaService.readContent(String.valueOf(asset.get("filePath")));
        MediaType mediaType = "image/png".equals(String.valueOf(asset.get("mimeType")))
                ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(mediaType)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                .eTag("\"" + asset.get("fileHash") + "\"")
                .body(content);
    }
}
