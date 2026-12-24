USE metro2_toilet;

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