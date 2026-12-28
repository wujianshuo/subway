package cn.metro2.toilet.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设施标签。一个厕所可以同时挂男厕、女厕、母婴室等多个标签。
 *
 * 标签只有两个来源：库内已经核实的明确字段，以及后台人工录入的 facility_tag 记录。
 * 不从设施名称和地址文本里猜性别。猜不出来的设施没有标签，乘客端显示类型待核实，
 * 不进入男厕、女厕、母婴室筛选结果。
 */
@Service
public class FacilityTagService {
    public static final String MALE = "MALE_TOILET";
    public static final String FEMALE = "FEMALE_TOILET";
    public static final String BABY = "BABY_CARE_ROOM";
    public static final String ACCESSIBLE = "ACCESSIBLE_TOILET";
    public static final String FAMILY = "FAMILY_TOILET";

    /** 允许写入的标签集合，与 V14 字典表一致。 */
    public static final Set<String> ALLOWED = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList(MALE, FEMALE, BABY, ACCESSIBLE, FAMILY)));

    private final JdbcTemplate jdbcTemplate;

    public FacilityTagService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 从设施行的明确字段推导标签。字段为空、为 null 或取值不认识时不产生标签，不做文本猜测。
     */
    public static Set<String> deriveFromColumns(Map<String, Object> row) {
        Set<String> tags = new LinkedHashSet<String>();
        if (row == null) {
            return tags;
        }
        String gender = upper(row.get("toilet_gender"));
        if ("MALE".equals(gender)) {
            tags.add(MALE);
        } else if ("FEMALE".equals(gender)) {
            tags.add(FEMALE);
        } else if ("FAMILY".equals(gender) || "THIRD".equals(gender)) {
            tags.add(FAMILY);
        } else if ("ACCESSIBLE".equals(gender)) {
            tags.add(ACCESSIBLE);
        }
        if (!isBlank(row.get("male_facility_desc"))) {
            tags.add(MALE);
        }
        if (!isBlank(row.get("female_facility_desc"))) {
            tags.add(FEMALE);
        }
        if (truthy(row.get("has_mother_baby"))) {
            tags.add(BABY);
        }
        if (truthy(row.get("has_accessible_facility"))) {
            tags.add(ACCESSIBLE);
        }
        String type = upper(row.get("facility_type"));
        if ("MOTHER_BABY_ROOM".equals(type)) {
            tags.add(BABY);
        } else if ("ACCESSIBLE_TOILET".equals(type)) {
            tags.add(ACCESSIBLE);
        } else if ("FAMILY_TOILET".equals(type) || "THIRD_TOILET".equals(type)) {
            tags.add(FAMILY);
        }
        return tags;
    }

    /** 后台人工录入的标签。 */
    public Set<String> manualTags(long facilityId) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT tag_code FROM facility_tag WHERE facility_id = ? ORDER BY tag_code",
                String.class, Long.valueOf(facilityId));
        return new LinkedHashSet<String>(rows);
    }

    /** 批量取人工标签，避免逐条查询。 */
    public Map<Long, Set<String>> manualTagsFor(List<Long> facilityIds) {
        Map<Long, Set<String>> result = new LinkedHashMap<Long, Set<String>>();
        if (facilityIds == null || facilityIds.isEmpty()) {
            return result;
        }
        StringBuilder marks = new StringBuilder();
        for (int i = 0; i < facilityIds.size(); i++) {
            marks.append(i == 0 ? "?" : ", ?");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT facility_id AS facilityId, tag_code AS tagCode FROM facility_tag WHERE facility_id IN ("
                        + marks + ") ORDER BY facility_id, tag_code", facilityIds.toArray());
        for (Map<String, Object> row : rows) {
            Long id = Long.valueOf(String.valueOf(row.get("facilityId")));
            Set<String> set = result.get(id);
            if (set == null) {
                set = new LinkedHashSet<String>();
                result.put(id, set);
            }
            set.add(String.valueOf(row.get("tagCode")));
        }
        return result;
    }

    /**
     * 汇总标签。tagsConfirmed 只有在设施本身已核实且确实有标签时才为 true，
     * 未核实设施即便历史资料写了母婴室，也只能作为待核实线索。
     */
    public static Map<String, Object> summarize(Map<String, Object> row, Set<String> derived, Set<String> manual) {
        Set<String> all = new LinkedHashSet<String>(derived);
        if (manual != null) {
            all.addAll(manual);
        }
        List<String> ordered = new ArrayList<String>(all);
        Collections.sort(ordered);
        boolean verified = "VERIFIED".equals(upper(row.get("verification_status")));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("tags", ordered);
        result.put("tagsConfirmed", Boolean.valueOf(verified && !ordered.isEmpty()));
        result.put("tagBasis", ordered.isEmpty()
                ? "无明确标签，按待核实处理"
                : (verified ? "来自库内明确字段与后台录入" : "资料有标注但设施未经现场核实，仅作线索"));
        return result;
    }

    /** 整组替换人工标签。只接受白名单内的标签，拼错直接拒绝。 */
    @Transactional
    public List<String> replaceManualTags(long facilityId, List<String> tags, String note, String actor) {
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM metro_facility WHERE id = ?", Integer.class, Long.valueOf(facilityId));
        if (exists == null || exists.intValue() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设施不存在");
        }
        Set<String> cleaned = new LinkedHashSet<String>();
        if (tags != null) {
            for (String tag : tags) {
                String code = upper(tag);
                if (code == null) {
                    continue;
                }
                if (!ALLOWED.contains(code)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "不在允许范围内的标签：" + tag);
                }
                cleaned.add(code);
            }
        }
        jdbcTemplate.update("DELETE FROM facility_tag WHERE facility_id = ?", Long.valueOf(facilityId));
        String trimmed = note == null || note.trim().isEmpty() ? null
                : (note.trim().length() > 500 ? note.trim().substring(0, 500) : note.trim());
        String sql = "INSERT INTO facility_tag (facility_id, tag_code, tag_source, evidence_note, created_by)"
                + " VALUES (?, ?, ?, ?, ?)";
        for (String code : cleaned) {
            jdbcTemplate.update(sql, Long.valueOf(facilityId), code, "MANUAL", trimmed, actor);
        }
        return new ArrayList<String>(cleaned);
    }

    /** 标签字典，供后台下拉使用。 */
    public List<Map<String, Object>> dictionary() {
        return jdbcTemplate.queryForList("SELECT tag_code AS tagCode, tag_label AS tagLabel, description "
                + " FROM facility_tag_dictionary ORDER BY sort_order");
    }

    private static String upper(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text.toUpperCase();
    }

    private static boolean isBlank(Object value) {
        return value == null || String.valueOf(value).trim().isEmpty();
    }

    /** 三态布尔：null 与不认识的字符串一律算未核实。 */
    private static boolean truthy(Object value) {
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue();
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        String text = upper(value);
        return "YES".equals(text) || "TRUE".equals(text) || "1".equals(text);
    }
}