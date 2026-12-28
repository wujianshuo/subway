-- V0.5.1 合并 main 分支带来的增量：媒体扩展、高德服务注册、令牌版本列。
-- admin_user 在 V6 已建，这里只补列和补数据。

-- 令牌版本号：修改密码时递增，使此前签发的管理令牌立即失效。
ALTER TABLE admin_user ADD COLUMN token_version INT NOT NULL DEFAULT 0 AFTER status;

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

-- 厕所配图：复用 media_asset（含 privacy_review_status 审核位），用 target_key 关联到三类对象。
-- target_key 形如 FACILITY:12 / CANDIDATE:GZ2-019-C01 / AMAP:B0FFFXXXXX。
CREATE TABLE IF NOT EXISTS toilet_media (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  target_key VARCHAR(120) NOT NULL,
  media_asset_id BIGINT NOT NULL,
  caption VARCHAR(300) NULL,
  sort_order INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_toilet_media_asset FOREIGN KEY (media_asset_id) REFERENCES media_asset(id),
  UNIQUE KEY uk_toilet_media (target_key, media_asset_id),
  KEY idx_toilet_media_target (target_key, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
