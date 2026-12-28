package cn.metro2.toilet.service;

import cn.metro2.toilet.media.JpegMetadataCleaner;
import cn.metro2.toilet.security.CurrentAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 现场照片管理。上传只做图片类型白名单校验、EXIF 清理和哈希去重；
 * 未经隐私审核的照片不会通过公开接口输出。
 */
@Service
public class MediaService {
    private static final Logger log = LoggerFactory.getLogger(MediaService.class);
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final Set<String> DECISIONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "APPROVED", "REJECTED", "NEEDS_RETAKE")));

    private final JdbcTemplate jdbcTemplate;

    @Value("${app.media.root:./data/media}")
    private String mediaRoot;

    public MediaService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static class StoredAsset {
        private final Long id;
        private final String assetCode;
        private final boolean deduplicated;
        private final int removedSegments;

        StoredAsset(Long id, String assetCode, boolean deduplicated, int removedSegments) {
            this.id = id;
            this.assetCode = assetCode;
            this.deduplicated = deduplicated;
            this.removedSegments = removedSegments;
        }

        public Long getId() { return id; }
        public String getAssetCode() { return assetCode; }
        public boolean isDeduplicated() { return deduplicated; }
        public int getRemovedSegments() { return removedSegments; }
    }

    @Transactional
    public StoredAsset store(MultipartFile file, Long stationId, Long facilityId, Long routeId, String sourceNote) {
        String uploader = CurrentAdmin.require().identity();
        if (file == null || file.isEmpty()) {
            throw badRequest("请选择要上传的照片");
        }
        if (file.getSize() > MAX_BYTES) {
            throw badRequest("单张照片不能超过8MB");
        }
        if (facilityId != null) {
            Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM metro_facility WHERE id = ?",
                    Integer.class, facilityId);
            if (count == null || count == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "关联设施不存在");
            }
        }
        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException exception) {
            throw badRequest("照片读取失败，请重新上传");
        }
        boolean jpeg = JpegMetadataCleaner.isJpeg(raw);
        boolean png = JpegMetadataCleaner.isPng(raw);
        if (!jpeg && !png) {
            // 只按文件头判断，不接受扩展名伪装，避免上传可执行或脚本内容。
            throw badRequest("只接受 JPEG 或 PNG 图片");
        }
        JpegMetadataCleaner.Result cleaned = jpeg ? JpegMetadataCleaner.strip(raw)
                : new JpegMetadataCleaner.Result(raw, false, false, 0);
        byte[] payload = cleaned.getData();
        String hash = sha256(payload);
        if (facilityId != null) {
            java.util.List<Long> existing = jdbcTemplate.queryForList(
                    "SELECT id FROM media_asset WHERE file_hash = ? AND facility_id = ?", Long.class, hash, facilityId);
            if (!existing.isEmpty()) {
                Long reused = existing.get(0);
                return new StoredAsset(reused, assetCodeOf(reused), true, cleaned.getRemovedSegments());
            }
        }
        String assetCode = "MA" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        String extension = jpeg ? "jpg" : "png";
        String relative = LocalDate.now().getYear() + "/"
                + String.format("%02d", LocalDate.now().getMonthValue()) + "/" + assetCode + "." + extension;
        try {
            Path directory = Paths.get(mediaRoot).toAbsolutePath().normalize().resolve(relative).getParent();
            Files.createDirectories(directory);
            Files.write(Paths.get(mediaRoot).toAbsolutePath().normalize().resolve(relative), payload);
        } catch (IOException exception) {
            log.error("照片写入失败 code={}", assetCode, exception);
            throw badRequest("照片保存失败，请检查服务器存储目录权限");
        }
        jdbcTemplate.update("INSERT INTO media_asset (asset_code, file_path, file_hash, media_type, "
                        + "privacy_review_status, source_note, station_id, facility_id, route_id, original_name, "
                        + "mime_type, file_size, exif_removed, captured_at, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(),NOW())",
                assetCode, relative, hash, jpeg ? "IMAGE_JPEG" : "IMAGE_PNG", "PENDING",
                sourceNote == null || sourceNote.trim().isEmpty() ? "现场采集" : trim(sourceNote, 500),
                stationId, facilityId, routeId, trim(file.getOriginalFilename(), 300),
                jpeg ? "image/jpeg" : "image/png", payload.length, cleaned.getRemovedSegments() > 0 ? 1 : 0);
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return new StoredAsset(id, assetCode, false, cleaned.getRemovedSegments());
    }

    public List<Map<String, Object>> list(Long facilityId, Long routeId, String status) {
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new java.util.ArrayList<Object>();
        if (facilityId != null) {
            where.append(" AND facility_id = ? ");
            args.add(facilityId);
        }
        if (routeId != null) {
            where.append(" AND route_id = ? ");
            args.add(routeId);
        }
        if (status != null && !status.trim().isEmpty()) {
            where.append(" AND privacy_review_status = ? ");
            args.add(status.trim().toUpperCase());
        }
        return jdbcTemplate.queryForList(
                "SELECT id, asset_code AS assetCode, media_type AS mediaType, file_hash AS fileHash, "
                        + "file_size AS fileSize, image_width AS imageWidth, image_height AS imageHeight, "
                        + "exif_removed AS exifRemoved, captured_at AS capturedAt, original_name AS originalName, "
                        + "privacy_review_status AS privacyStatus, privacy_reviewed_by AS privacyReviewedBy, "
                        + "privacy_reviewed_at AS privacyReviewedAt, privacy_note AS privacyNote, station_id AS stationId, "
                        + "facility_id AS facilityId, route_id AS routeId, source_note AS sourceNote "
                        + "FROM media_asset" + where + " ORDER BY id DESC LIMIT 200", args.toArray());
    }

    @Transactional
    public Map<String, Object> reviewPrivacy(long assetId, String decision, String note) {
        String reviewer = CurrentAdmin.require().identity();
        String action = decision == null ? "" : decision.trim().toUpperCase();
        if (!DECISIONS.contains(action)) {
            throw badRequest("隐私审核结论只能是 APPROVED、REJECTED 或 NEEDS_RETAKE");
        }
        if (!"APPROVED".equals(action) && (note == null || note.trim().length() < 2)) {
            throw badRequest("驳回或要求重拍时必须写明原因");
        }
        if (action.equals("APPROVED")) {
            Map<String, Object> asset = load(assetId);
            if (!isTruthy(asset.get("exif_removed")) && "IMAGE_JPEG".equals(String.valueOf(asset.get("media_type")))) {
                throw badRequest("该照片尚未完成元数据清理，不能直接通过隐私审核");
            }
        }
        jdbcTemplate.update("UPDATE media_asset SET privacy_review_status=?, privacy_reviewed_by=?, "
                + "privacy_reviewed_at=NOW(), privacy_note=? WHERE id=?", action, reviewer, trim(note, 500), assetId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("assetId", assetId);
        result.put("privacyStatus", action);
        result.put("reviewedBy", reviewer);
        return result;
    }

    public Map<String, Object> findForDelivery(String assetCode) {
        try {
            return jdbcTemplate.queryForMap("SELECT id, asset_code AS assetCode, file_path AS filePath, "
                    + "mime_type AS mimeType, privacy_review_status AS privacyStatus, file_hash AS fileHash "
                    + "FROM media_asset WHERE asset_code = ?", assetCode);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

    /** 后台预览用：不受隐私审核状态限制，只有登录且具备照片权限的管理员能取到。 */
    public Map<String, Object> findForAdmin(long assetId) {
        try {
            return jdbcTemplate.queryForMap("SELECT id, asset_code AS assetCode, file_path AS filePath, "
                    + "mime_type AS mimeType, privacy_review_status AS privacyStatus, file_hash AS fileHash, "
                    + "exif_removed AS exifRemoved FROM media_asset WHERE id = ?", assetId);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

    public byte[] readContent(String relativePath) {
        try {
            Path root = Paths.get(mediaRoot).toAbsolutePath().normalize();
            Path target = root.resolve(relativePath).normalize();
            if (!target.startsWith(root)) {
                throw badRequest("照片路径不合法");
            }
            return Files.readAllBytes(target);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "照片文件不存在或暂不可读");
        }
    }

    private Map<String, Object> load(long assetId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM media_asset WHERE id = ?", assetId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "照片记录不存在");
        }
    }

    private String assetCodeOf(Long assetId) {
        return jdbcTemplate.queryForObject("SELECT asset_code FROM media_asset WHERE id = ?", String.class, assetId);
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String cleaned = value.trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max);
    }

    /** MySQL 的 TINYINT(1) 可能被驱动映射为 Boolean 或 Number，统一判断。 */
    private static boolean isTruthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        return value instanceof Number && ((Number) value).intValue() != 0;
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data);
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                String hex = Integer.toHexString(b & 0xFF);
                if (hex.length() == 1) {
                    builder.append('0');
                }
                builder.append(hex);
            }
            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算文件摘要", exception);
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
