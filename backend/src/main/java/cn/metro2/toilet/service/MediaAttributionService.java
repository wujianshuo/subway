package cn.metro2.toilet.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 图片署名摘要：把长授权文本压缩成「许可 + 作者」短格式，并给出原始链接。 */
@Service
public class MediaAttributionService {
    private static final Pattern LICENSE = Pattern.compile("(CC[ _-]?BY[ _-]?S[AB]|CC[ _-]?BY|CC0|PUBLIC[ _-]?DOMAIN|GFDL)[^|｜?]{0,12}", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTIST = Pattern.compile("(?:作者[:：]|[?|｜]*\\d\\.\\d[?|｜]+)[:?\\s]*([^|｜?\\s]{2,60}?)\\?https", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL = Pattern.compile("(https?://[^|｜?\\s]+)");

    private final JdbcTemplate jdbcTemplate;

    public MediaAttributionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 从 media_asset.source_note 里解析许可、作者、原文链接。 */
    public void enrich(Map<String, Object> item, Object assetId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select source_note from media_asset where id = ?", assetId);
        if (rows.isEmpty()) {
            return;
        }
        String note = String.valueOf(rows.get(0).get("source_note"));
        String license = first(note, LICENSE);
        String artist = first(note, ARTIST);
        String url = first(note, URL);
        if (!license.isEmpty()) { item.put("license", license); }
        if (!artist.isEmpty()) { item.put("artist", artist); }
        if (!url.isEmpty()) { item.put("pageUrl", url); }
    }

    private static String first(String text, Pattern pattern) {
        if (text == null) {
            return "";
        }
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return "";
    }

    public void enrichBatch(List<Map<String, Object>> items) {
        for (Map<String, Object> item : items) {
            enrich(item, item.get("assetId"));
        }
    }

    public List<String> debugLicenses() {
        return Arrays.asList("CC BY 4.0", "CC BY-SA 4.0", "CC0 1.0");
    }
}