package cn.metro2.toilet.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 高德兴趣点的可信度分级。第三方地图标注不是本系统核实过的厕所，
 * 商场类兴趣点更不能当成厕所入口导航。
 */
public class AmapEligibilityTest {

    @Test
    void 市政公厕类目为地图参考位置() {
        assertEquals("PUBLIC_TOILET", AmapWebServiceClient.classify("200300"));
        assertEquals("POI_REFERENCE_ONLY", AmapWebServiceClient.eligibility("PUBLIC_TOILET"));
    }

    @Test
    void 商场类目不得作为厕所导航目标() {
        assertEquals("BUILDING_TOILET", AmapWebServiceClient.classify("060101"));
        assertEquals("BUILDING_CANDIDATE", AmapWebServiceClient.eligibility("BUILDING_TOILET"));
    }

    @Test
    void 其他类目不可导航() {
        assertEquals("OTHER", AmapWebServiceClient.classify("999999"));
        assertEquals("NOT_NAVIGABLE", AmapWebServiceClient.eligibility("OTHER"));
        assertEquals("NOT_NAVIGABLE", AmapWebServiceClient.eligibility(null));
    }

    @Test
    void 错误码给出可执行提示() {
        assertTrue(AmapWebServiceClient.hintFor("10009").contains("Web服务"));
        assertTrue(AmapWebServiceClient.hintFor("10003").contains("配额"));
        assertEquals("", AmapWebServiceClient.hintFor("9999"));
        assertEquals("", AmapWebServiceClient.hintFor(null));
    }

    @Test
    void 空类目码归为其他() {
        assertEquals("OTHER", AmapWebServiceClient.classify(null));
        assertTrue(AmapWebServiceClient.eligibility("PUBLIC_TOILET").length() > 0);
        assertFalse(AmapWebServiceClient.eligibility("OTHER").equals("POI_REFERENCE_ONLY"));
    }
}