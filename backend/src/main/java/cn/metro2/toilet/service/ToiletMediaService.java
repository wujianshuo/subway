package cn.metro2.toilet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 厕所配图：后台人工上传或现场拍摄，落 media_asset 并带审核位；不自动抓取第三方图片。 */
@Service
public class ToiletMediaService {
    private static final Logger log = LoggerFactory.getLogger(ToiletMediaService.class);
    private static final Pattern TARGET = Pattern.compile("^(FACILITY|CANDIDATE|AMAP):[A-Za-z0-9_.-]{1,90}$");
    private static final List<String> ALLOWED = Arrays.asList("image/jpeg", "image/jpg", "image/png", "image/webp");
    private static final long MAX_BYTES = 8L * 1024L * 1024L;

    private final JdbcTemplate jdbcTemplate;
    private final Path uploadRoot;

    public ToiletMediaService(JdbcTemplate jdbcTemplate, @Value("${app.upload-dir:}") String uploadDir) {
        this.jdbcTemplate = jdbcTemplate;
        String dir = uploadDir == null || uploadDir.trim().isEmpty()
                ? Paths.get(System.getProperty("user.dir"), "data", "uploads").toString()
                : uploadDir.trim();
        this.uploadRoot = Paths.get(dir).toAbsolutePath().normalize();
    }

    public static class MediaException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int status;
        private final String code;

        public MediaException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }
    }

    public Map<String, Object> upload(String targetKey, MultipartFile file, String caption, String sourceNote) {
        if (targetKey == null || !TARGET.matcher(targetKey).matches()) {
            throw new MediaException(400, "BAD_TARGET_KEY", "targetKey 需形如 FACILITY:12 或 CANDIDATE:GZ2-019-C01。");
        }
        if (file == null || file.isEmpty()) {
            throw new MediaException(400, "FILE_MISSING", "请选择要上传的图片文件。");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!ALLOWED.contains(contentType)) {
            throw new MediaException(415, "UNSUPPORTED_TYPE", "只接受 JPEG / PNG / WebP 图片。");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new MediaException(413, "FILE_TOO_LARGE", "单张图片请控制在 8MB 以内。");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new MediaException(500, "READ_FAILED", "读取上传内容失败。");
        }
        String month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        String ext = contentType.endsWith("png") ? "png" : (contentType.endsWith("webp") ? "webp" : "jpg");
        String relative = month + "/" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path target = uploadRoot.resolve(relative).normalize();
        if (!target.startsWith(uploadRoot)) {
            throw new MediaException(400, "BAD_PATH", "保存路径不合法。");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException ex) {
            throw new MediaException(500, "STORE_FAILED", "保存图片失败：" + ex.getMessage());
        }
        String hash = sha256(bytes);
        Integer duplicated = jdbcTemplate.queryForObject(
                "select count(*) from media_asset where file_hash = ?", Integer.class, hash);
        if (duplicated != null && duplicated > 0) {
            throw new MediaException(409, "DUPLICATE_IMAGE", "这张图片此前已上传过（SHA-256 相同）。");
        }
        final String assetCode = "MD" + hash.substring(0, 12).toUpperCase();
        final String note = sourceNote == null || sourceNote.trim().isEmpty()
                ? "后台人工上传，待隐私与版权复核" : sourceNote.trim();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "insert into media_asset (asset_code, file_path, file_hash, media_type, captured_at,"
                            + " privacy_review_status, source_note) values (?, ?, ?, 'IMAGE', NOW(), 'PENDING', ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, assetCode);
            ps.setString(2, relative);
            ps.setString(3, hash);
            ps.setString(4, note);
            return ps;
        }, keyHolder);
        long assetId = keyHolder.getKey() == null ? 0L : keyHolder.getKey().longValue();
        Integer maxSort = jdbcTemplate.queryForObject(
                "select coalesce(max(sort_order), 0) from toilet_media where target_key = ?", Integer.class, targetKey);
        jdbcTemplate.update("insert into toilet_media (target_key, media_asset_id, caption, sort_order) values (?, ?, ?, ?)",
                targetKey, Long.valueOf(assetId), caption, Integer.valueOf(maxSort == null ? 1 : maxSort + 1));
        log.info("新增厕所配图 target={} assetId={} 状态 PENDING", targetKey, Long.valueOf(assetId));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("assetId", Long.valueOf(assetId));
        result.put("assetCode", assetCode);
        result.put("targetKey", targetKey);
        result.put("reviewStatus", "PENDING");
        result.put("bytes", Integer.valueOf(bytes.length));
        result.put("message", "已保存，审核通过后才会显示在乘客端。");
        return result;
    }

    public List<Map<String, Object>> list(String targetKey, boolean adminView) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        if (targetKey == null || !TARGET.matcher(targetKey).matches()) {
            return rows;
        }
        String sql = "select m.id, m.asset_code, m.privacy_review_status, m.source_note, t.caption"
                + " from toilet_media t join media_asset m on m.id = t.media_asset_id"
                + " where t.target_key = ?";
        if (!adminView) {
            sql = sql + " and m.privacy_review_status = 'APPROVED'";
        }
        sql = sql + " order by t.sort_order, m.id";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql, targetKey)) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("assetId", row.get("id"));
            item.put("assetCode", row.get("asset_code"));
            item.put("caption", row.get("caption"));
            item.put("reviewStatus", row.get("privacy_review_status"));
            item.put("sourceNote", row.get("source_note"));
            item.put("url", "/api/v1/media/" + row.get("id"));
            rows.add(item);
        }
        return rows;
    }

    public Map<String, Object> approve(long assetId, String reviewer) {
        int rows = jdbcTemplate.update("update media_asset set privacy_review_status = 'APPROVED' where id = ?",
                Long.valueOf(assetId));
        if (rows == 0) {
            throw new MediaException(404, "ASSET_NOT_FOUND", "图片记录不存在。");
        }
        log.info("图片 {} 审核通过，审核人 {}", Long.valueOf(assetId), reviewer);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("assetId", Long.valueOf(assetId));
        result.put("reviewStatus", "APPROVED");
        result.put("reviewer", reviewer);
        return result;
    }

    public byte[] readContent(long assetId, boolean adminView, String[] contentTypeOut) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select file_path, media_type, privacy_review_status from media_asset where id = ?",
                Long.valueOf(assetId));
        if (rows.isEmpty()) {
            throw new MediaException(404, "ASSET_NOT_FOUND", "图片记录不存在。");
        }
        Map<String, Object> row = rows.get(0);
        if (!adminView && !"APPROVED".equals(String.valueOf(row.get("privacy_review_status")))) {
            throw new MediaException(403, "NOT_APPROVED", "该图片尚未通过审核。");
        }
        Path resolved = uploadRoot.resolve(String.valueOf(row.get("file_path"))).normalize();
        if (!resolved.startsWith(uploadRoot) || !Files.exists(resolved)) {
            throw new MediaException(410, "FILE_GONE", "图片文件已不在磁盘上。");
        }
        contentTypeOut[0] = guessContentType(String.valueOf(row.get("file_path")));
        try {
            return Files.readAllBytes(resolved);
        } catch (IOException ex) {
            throw new MediaException(410, "FILE_GONE", "图片文件读取失败。");
        }
    }

    /** 批量取多个对象的已审核图片，避免逐项查询。 */
    public Map<String, List<Map<String, Object>>> listForKeys(java.util.Collection<String> keys) {
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<String, List<Map<String, Object>>>();
        List<String> valid = new ArrayList<String>();
        for (String key : keys) {
            if (key != null && TARGET.matcher(key).matches() && !valid.contains(key)) {
                valid.add(key);
            }
        }
        if (valid.isEmpty()) {
            return grouped;
        }
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < valid.size(); i++) {
            placeholders.append(i == 0 ? "?" : ", ?");
        }
        String sql = "select t.target_key, m.id, m.asset_code, t.caption, m.source_note"
                + " from toilet_media t join media_asset m on m.id = t.media_asset_id"
                + " where m.privacy_review_status = 'APPROVED' and t.target_key in (" + placeholders + ")"
                + " order by t.target_key, t.sort_order, m.id";
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql, valid.toArray())) {
            String key = String.valueOf(row.get("target_key"));
            List<Map<String, Object>> list = grouped.get(key);
            if (list == null) {
                list = new ArrayList<Map<String, Object>>();
                grouped.put(key, list);
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("assetId", row.get("id"));
            item.put("assetCode", row.get("asset_code"));
            item.put("caption", row.get("caption"));
            item.put("sourceNote", row.get("source_note"));
            item.put("url", "/api/v1/media/" + row.get("id"));
            list.add(item);
        }
        return grouped;
    }

    /** media_asset.media_type 存的是 IMAGE 这种大类，不能直接当 MIME 用。 */
    private static String guessContentType(String filePath) {
        String lower = filePath.toLowerCase();
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            StringBuilder builder = new StringBuilder();
            for (byte b : digest.digest(bytes)) {
                builder.append(Character.forDigit((b >> 4) & 15, 16));
                builder.append(Character.forDigit(b & 15, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法计算图片哈希", ex);
        }
    }
}
