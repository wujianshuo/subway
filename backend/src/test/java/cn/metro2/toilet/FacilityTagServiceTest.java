package cn.metro2.toilet;

import cn.metro2.toilet.service.FacilityTagService;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标签只来自明确字段与后台录入。名称里写着"母婴室""卫生间"但字段为空时不得产生标签，
 * 这是取消 UNISEX 自动归类后男厕/女厕/母婴室筛选是否可信的关键。
 */
public class FacilityTagServiceTest {

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> map = new HashMap<String, Object>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    @Test
    void 名称含母婴但字段未标注时不产生标签() {
        Set<String> tags = FacilityTagService.deriveFromColumns(row(
                "facility_name", "站厅母婴室", "location_desc", "站内母婴室", "facility_type", "STATION_TOILET"));
        assertTrue(tags.isEmpty(), "不得从名称推断标签，实际 " + tags);
    }

    @Test
    void 名称含男女字样不产生性别标签() {
        Set<String> tags = FacilityTagService.deriveFromColumns(row(
                "facility_name", "男女卫生间", "facility_type", "STATION_TOILET"));
        assertTrue(tags.isEmpty());
    }

    @Test
    void 三态字段为null视为未核实() {
        Set<String> tags = FacilityTagService.deriveFromColumns(row(
                "has_mother_baby", null, "has_accessible_facility", null, "toilet_gender", null));
        assertTrue(tags.isEmpty());
    }

    @Test
    void toilet_gender明确取值产生标签() {
        assertTrue(FacilityTagService.deriveFromColumns(row("toilet_gender", "MALE")).contains(FacilityTagService.MALE));
        assertTrue(FacilityTagService.deriveFromColumns(row("toilet_gender", "female")).contains(FacilityTagService.FEMALE));
        assertTrue(FacilityTagService.deriveFromColumns(row("toilet_gender", "FAMILY")).contains(FacilityTagService.FAMILY));
        assertTrue(FacilityTagService.deriveFromColumns(row("toilet_gender", "UNISEX")).isEmpty(),
                "UNISEX 不再作为自动归类结果");
    }

    @Test
    void 一个设施可以同时挂多个标签() {
        Set<String> tags = FacilityTagService.deriveFromColumns(row(
                "has_mother_baby", Boolean.TRUE, "has_accessible_facility", Boolean.TRUE,
                "male_facility_desc", "男厕位2个", "facility_type", "ACCESSIBLE_TOILET"));
        Set<String> expected = new LinkedHashSet<String>();
        expected.add(FacilityTagService.BABY);
        expected.add(FacilityTagService.ACCESSIBLE);
        expected.add(FacilityTagService.MALE);
        assertEquals(expected, tags);
    }

    @Test
    void 未核实设施的标签不算已确认() {
        Map<String, Object> facility = row("verification_status", "PENDING", "has_mother_baby", Boolean.TRUE);
        Map<String, Object> summary = FacilityTagService.summarize(facility,
                FacilityTagService.deriveFromColumns(facility), null);
        assertEquals(Boolean.FALSE, summary.get("tagsConfirmed"));
        assertFalse(String.valueOf(summary.get("tagBasis")).contains("后台录入"));
    }

    @Test
    void 已核实且有标签才算已确认() {
        Map<String, Object> facility = row("verification_status", "VERIFIED", "has_mother_baby", Boolean.TRUE);
        Map<String, Object> summary = FacilityTagService.summarize(facility,
                FacilityTagService.deriveFromColumns(facility), null);
        assertEquals(Boolean.TRUE, summary.get("tagsConfirmed"));
    }

    @Test
    void 已核实但没有任何标签仍是待核实() {
        Map<String, Object> facility = row("verification_status", "VERIFIED", "facility_type", "STATION_TOILET");
        Map<String, Object> summary = FacilityTagService.summarize(facility,
                FacilityTagService.deriveFromColumns(facility), null);
        assertEquals(Boolean.FALSE, summary.get("tagsConfirmed"));
        assertEquals("无明确标签，按待核实处理", summary.get("tagBasis"));
    }

    @Test
    void 后台录入标签并入结果() {
        Map<String, Object> facility = row("verification_status", "VERIFIED");
        Set<String> manual = new LinkedHashSet<String>();
        manual.add(FacilityTagService.FEMALE);
        Map<String, Object> summary = FacilityTagService.summarize(facility,
                FacilityTagService.deriveFromColumns(facility), manual);
        assertEquals(Boolean.TRUE, summary.get("tagsConfirmed"));
        assertEquals(1, ((java.util.List<?>) summary.get("tags")).size());
    }
}