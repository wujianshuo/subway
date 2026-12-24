USE metro2_toilet;

-- 高德 Web 服务：只做站点坐标解析与周边厕所实时检索。POI 结果不入库，因此 storage_allowed 记为 NO_REALTIME_DISPLAY。
INSERT INTO data_source
  (source_code, source_name, source_type, source_url, access_method, permission_status, reuse_license,
   enabled, notes, access_frequency, storage_allowed, display_allowed, redistribution_allowed,
   attribution_requirement, last_checked_at)
VALUES
  ('AMAP_WEB_SERVICE', '高德地图开放平台 Web 服务', 'THIRD_PARTY_MAP_API', 'https://lbs.amap.com/api/webservice/summary',
   'REST_REALTIME_QUERY', 'KEY_ISSUED_BY_OWNER', '按高德开放平台服务协议使用；禁止批量抓取与独立建库',
   1, '用于地铁站坐标解析（写入 metro_station，标记待复核）与站点 2 公里内厕所实时检索（仅透传展示，不写设施表）。',
   'ON_DEMAND', 'NO_REALTIME_DISPLAY', 'ATTRIBUTED_DISPLAY', 'NOT_FOR_REDISTRIBUTION',
   '署名：含高德地图数据', NOW())
ON DUPLICATE KEY UPDATE source_name = VALUES(source_name), notes = VALUES(notes), last_checked_at = NOW();