package cn.metro2.toilet;

import cn.metro2.toilet.service.GeoMath;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 500 米业务边界依赖这段距离计算。前端 haversineMeters 使用同一公式与同一地球半径，
 * 两侧算出的距离必须一致，否则会出现"前端显示 480 米、后端判定超范围"的矛盾。
 */
public class GeoMathTest {
    /** 公园前站坐标，取自 V2 迁移数据。 */
    private static final double LNG = 113.264183;
    private static final double LAT = 23.125419;

    @Test
    void 同一点距离为零() {
        assertEquals(0D, GeoMath.metersBetween(LNG, LAT, LNG, LAT), 0.001D);
    }

    @Test
    void 纬度一度约一百一十一公里() {
        assertEquals(111194.93D, GeoMath.metersBetween(LNG, LAT, LNG, LAT + 1D), 1D);
    }

    @Test
    void 五百米边界内外判定() {
        double inside = GeoMath.metersBetween(LNG, LAT, LNG + 0.0048D, LAT);
        double outside = GeoMath.metersBetween(LNG, LAT, LNG + 0.0049D, LAT);
        assertEquals(490.85D, inside, 1D);
        assertEquals(501.08D, outside, 1D);
        assertTrue(inside <= 500D, "0.0048 度应在 500 米以内，实际 " + inside);
        assertTrue(outside > 500D, "0.0049 度应超出 500 米，实际 " + outside);
    }

    @Test
    void 坐标缺失或越界返回负一() {
        assertEquals(-1D, GeoMath.metersBetween(null, LAT, LNG, LAT));
        assertEquals(-1D, GeoMath.metersBetween(LNG, LAT, 0D, 0D));
        assertEquals(-1D, GeoMath.metersBetween(LNG, LAT, LAT, LNG));
        assertEquals(-1, GeoMath.metersBetween(BigDecimal.valueOf(LNG), BigDecimal.valueOf(LAT), null, null));
    }

    @Test
    void 与前端同公式结果一致() {
        // 前端 amapBrowser.haversineMeters 对同一组坐标算出 695.37 米。
        assertEquals(695.37D, GeoMath.metersBetween(LNG, LAT, LNG + 0.0068D, LAT), 0.5D);
    }
}