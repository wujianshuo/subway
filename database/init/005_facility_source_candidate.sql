USE metro2_toilet;

-- 历史公开资料中的设施候选；不是正式厕所设施，不含导航坐标，不可导航。
CREATE TABLE IF NOT EXISTS facility_source_candidate (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  candidate_code VARCHAR(80) NOT NULL UNIQUE,
  station_id BIGINT NOT NULL,
  candidate_type VARCHAR(40) NOT NULL,
  candidate_name VARCHAR(200) NOT NULL,
  location_desc VARCHAR(1200) NOT NULL,
  source_id BIGINT NOT NULL,
  source_document_date VARCHAR(10) NOT NULL,
  source_pdf_page_index INT NOT NULL,
  source_legend VARCHAR(200) NULL,
  source_note VARCHAR(1000) NULL,
  verification_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_FIELD_VERIFICATION',
  current_status VARCHAR(40) NOT NULL DEFAULT 'HISTORICAL_REFERENCE',
  is_navigation_eligible TINYINT(1) NOT NULL DEFAULT 0,
  reviewed_by VARCHAR(100) NULL,
  reviewed_at DATETIME NULL,
  review_note VARCHAR(1000) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_candidate_station FOREIGN KEY (station_id) REFERENCES metro_station(id),
  CONSTRAINT fk_candidate_source FOREIGN KEY (source_id) REFERENCES data_source(id),
  KEY idx_candidate_station (station_id, verification_status),
  KEY idx_candidate_source (source_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
