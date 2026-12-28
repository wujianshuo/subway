package cn.metro2.toilet.service;

import java.math.BigDecimal;

/**
 * 平面距离计算。全站统一使用 GCJ02 经纬度，500 米边界判定以此为准。
 *
 * <p>不依赖第三方返回的 distance 字段：高德给出的距离按路径或中心点计算，
 * 与"以站点坐标为圆心的直线距离"不完全一致，检索边界必须自己算一次。
 */
public final class GeoMath {
    /** 地球半径，米。与前端 haversineMeters 取同一常量，保证两侧算出的距离一致。 */
    private static final double EARTH_RADIUS = 6371000D;

    private GeoMath() {
    }

    /** 两点直线距离，单位米。任一坐标缺失返回 -1。 */
    public static double metersBetween(Double fromLng, Double fromLat, Double toLng, Double toLat) {
        if (fromLng == null || fromLat == null || toLng == null || toLat == null) {
            return -1D;
        }
        if (!isUsable(fromLng, fromLat) || !isUsable(toLng, toLat)) {
            return -1D;
        }
        double radLat1 = Math.toRadians(fromLat);
        double radLat2 = Math.toRadians(toLat);
        double dLat = radLat2 - radLat1;
        double dLng = Math.toRadians(toLng - fromLng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(radLat1) * Math.cos(radLat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS * Math.asin(Math.min(1D, Math.sqrt(a)));
    }

    public static int metersBetween(BigDecimal fromLng, BigDecimal fromLat, BigDecimal toLng, BigDecimal toLat) {
        double value = metersBetween(deg(fromLng), deg(fromLat), deg(toLng), deg(toLat));
        return value < 0 ? -1 : (int) Math.round(value);
    }

    public static int metersBetween(double[] from, double[] to) {
        double value = metersBetween(from[0], from[1], to[0], to[1]);
        return value < 0 ? -1 : (int) Math.round(value);
    }

    public static Double deg(BigDecimal value) {
        return value == null ? null : Double.valueOf(value.doubleValue());
    }

    /**
     * 坐标是否可用。只挡空值、非数字、超出经纬度取值范围和 (0,0) 占位值，
     * 不做城市范围校验：范围校验见 withinGuangzhou，混用会把正常坐标判成无效。
     */
    public static boolean isUsable(Double lng, Double lat) {
        if (lng == null || lat == null) {
            return false;
        }
        double x = lng.doubleValue();
        double y = lat.doubleValue();
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isInfinite(x) || Double.isInfinite(y)) {
            return false;
        }
        if (x == 0D && y == 0D) {
            return false;
        }
        return x >= -180D && x <= 180D && y >= -90D && y <= 90D;
    }

    /** 广州大致范围，用于挡掉经纬度写反和明显不在本地的脏数据。 */
    public static boolean withinGuangzhou(Double lng, Double lat) {
        if (!isUsable(lng, lat)) {
            return false;
        }
        return lng.doubleValue() >= 112.8D && lng.doubleValue() <= 113.9D
                && lat.doubleValue() >= 22.6D && lat.doubleValue() <= 23.9D;
    }
}