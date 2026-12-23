USE metro2_toilet;

-- 将一条站点级原始资料拆成多个“待人工判定的文本片段”。
-- 注意：片段仍不是厕所事实，不自动推断设施类别、开放状态或坐标。
CREATE TABLE IF NOT EXISTS crawl_raw_fragment (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  raw_record_id BIGINT NOT NULL,
  station_id BIGINT NULL,
  parent_fragment_id BIGINT NULL,
  fragment_no INT NOT NULL,
  raw_text VARCHAR(1500) NOT NULL,
  proposed_facility_type VARCHAR(40) NOT NULL DEFAULT 'UNCLASSIFIED',
  review_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_REVIEW',
  review_note VARCHAR(1000) NULL,
  reviewed_by VARCHAR(100) NULL,
  reviewed_at DATETIME NULL,
  facility_id BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_fragment_raw_record FOREIGN KEY (raw_record_id) REFERENCES crawl_raw_record(id),
  CONSTRAINT fk_fragment_station FOREIGN KEY (station_id) REFERENCES metro_station(id),
  CONSTRAINT fk_fragment_parent FOREIGN KEY (parent_fragment_id) REFERENCES crawl_raw_fragment(id),
  CONSTRAINT fk_fragment_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id),
  UNIQUE KEY uk_raw_fragment_no (raw_record_id, fragment_no),
  KEY idx_fragment_review_status (review_status, created_at),
  KEY idx_fragment_station (station_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 让迁移可以安全重复执行。
SET @verified_by_exists = (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'metro_facility' AND COLUMN_NAME = 'verified_by'
);
SET @ddl_verified_by = IF(
  @verified_by_exists = 0,
  'ALTER TABLE metro_facility ADD COLUMN verified_by VARCHAR(100) NULL COMMENT ''人工实地核实人''',
  'SELECT 1'
);
PREPARE stmt_verified_by FROM @ddl_verified_by;
EXECUTE stmt_verified_by;
DEALLOCATE PREPARE stmt_verified_by;

SET @verification_note_exists = (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'metro_facility' AND COLUMN_NAME = 'verification_note'
);
SET @ddl_verification_note = IF(
  @verification_note_exists = 0,
  'ALTER TABLE metro_facility ADD COLUMN verification_note VARCHAR(1000) NULL COMMENT ''人工实地核实说明''',
  'SELECT 1'
);
PREPARE stmt_verification_note FROM @ddl_verification_note;
EXECUTE stmt_verification_note;
DEALLOCATE PREPARE stmt_verification_note;

-- 审核内容与“是否经过实地核实”是两个不同状态：
-- CLASSIFIED 只表示有人完成了类别整理；新建的正式设施仍为 DRAFT/PENDING，不能面向乘客展示。
