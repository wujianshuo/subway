CREATE DATABASE IF NOT EXISTS metro2_toilet CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE metro2_toilet;

CREATE TABLE IF NOT EXISTS metro_line (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  line_code VARCHAR(20) NOT NULL UNIQUE,
  line_name VARCHAR(100) NOT NULL,
  city_name VARCHAR(50) NOT NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS data_source (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  source_code VARCHAR(64) NOT NULL UNIQUE,
  source_name VARCHAR(200) NOT NULL,
  source_type VARCHAR(40) NOT NULL,
  source_url VARCHAR(1000) NULL,
  access_method VARCHAR(40) NOT NULL,
  permission_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_REVIEW',
  reuse_license VARCHAR(500) NULL,
  enabled TINYINT(1) NOT NULL DEFAULT 0,
  notes VARCHAR(1000) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS metro_station (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  line_id BIGINT NOT NULL,
  station_code VARCHAR(40) NOT NULL UNIQUE,
  station_name VARCHAR(100) NOT NULL,
  station_order INT NOT NULL,
  longitude DECIMAL(11,7) NULL,
  latitude DECIMAL(10,7) NULL,
  coordinate_system VARCHAR(20) NULL,
  is_transfer TINYINT(1) NULL,
  transfer_lines VARCHAR(200) NULL,
  data_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_OFFICIAL_VERIFICATION',
  source_note VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_station_line FOREIGN KEY (line_id) REFERENCES metro_line(id),
  UNIQUE KEY uk_line_station_order (line_id, station_order),
  KEY idx_station_name (station_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS metro_facility (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_code VARCHAR(64) NOT NULL UNIQUE,
  station_id BIGINT NOT NULL,
  facility_name VARCHAR(150) NOT NULL,
  facility_type VARCHAR(40) NOT NULL,
  toilet_gender VARCHAR(30) NULL,
  in_station TINYINT(1) NULL,
  paid_area_status VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN',
  floor_desc VARCHAR(100) NULL,
  exit_no VARCHAR(50) NULL,
  location_desc VARCHAR(1000) NULL,
  has_mother_baby TINYINT(1) NULL,
  has_accessible_facility TINYINT(1) NULL,
  operating_status VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN',
  verification_status VARCHAR(40) NOT NULL DEFAULT 'PENDING',
  last_crawled_at DATETIME NULL,
  last_verified_at DATETIME NULL,
  source_id BIGINT NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_facility_station FOREIGN KEY (station_id) REFERENCES metro_station(id),
  CONSTRAINT fk_facility_source FOREIGN KEY (source_id) REFERENCES data_source(id),
  KEY idx_facility_station_status (station_id, status),
  KEY idx_facility_verification (verification_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS facility_navigation_target (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_id BIGINT NOT NULL,
  target_type VARCHAR(40) NOT NULL,
  target_name VARCHAR(200) NOT NULL,
  longitude DECIMAL(11,7) NOT NULL,
  latitude DECIMAL(10,7) NOT NULL,
  coordinate_system VARCHAR(20) NOT NULL DEFAULT 'GCJ02',
  precision_level VARCHAR(40) NOT NULL,
  verified TINYINT(1) NOT NULL DEFAULT 0,
  verification_note VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_target_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id),
  KEY idx_target_facility (facility_id),
  KEY idx_target_verified (verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS facility_route (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_id BIGINT NOT NULL,
  route_name VARCHAR(200) NOT NULL,
  start_point_desc VARCHAR(500) NOT NULL,
  route_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
  verified_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_route_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS media_asset (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  asset_code VARCHAR(64) NOT NULL UNIQUE,
  file_path VARCHAR(1000) NOT NULL,
  file_hash CHAR(64) NULL,
  media_type VARCHAR(40) NOT NULL,
  captured_at DATETIME NULL,
  privacy_review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  source_note VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS facility_route_step (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  route_id BIGINT NOT NULL,
  step_order INT NOT NULL,
  instruction VARCHAR(1000) NOT NULL,
  landmark VARCHAR(200) NULL,
  direction VARCHAR(40) NULL,
  distance_desc VARCHAR(100) NULL,
  media_asset_id BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_step_route FOREIGN KEY (route_id) REFERENCES facility_route(id),
  CONSTRAINT fk_step_media FOREIGN KEY (media_asset_id) REFERENCES media_asset(id),
  UNIQUE KEY uk_route_step (route_id, step_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS crawl_task_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_code VARCHAR(64) NOT NULL,
  trigger_type VARCHAR(30) NOT NULL,
  started_at DATETIME NOT NULL,
  finished_at DATETIME NULL,
  task_status VARCHAR(30) NOT NULL DEFAULT 'RUNNING',
  fetched_count INT NOT NULL DEFAULT 0,
  inserted_count INT NOT NULL DEFAULT 0,
  updated_count INT NOT NULL DEFAULT 0,
  conflict_count INT NOT NULL DEFAULT 0,
  failed_count INT NOT NULL DEFAULT 0,
  error_summary TEXT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_crawl_task_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS crawl_raw_record (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  source_id BIGINT NOT NULL,
  external_record_id VARCHAR(200) NULL,
  raw_payload JSON NOT NULL,
  payload_hash CHAR(64) NOT NULL,
  processing_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  processed_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_raw_task FOREIGN KEY (task_id) REFERENCES crawl_task_log(id),
  CONSTRAINT fk_raw_source FOREIGN KEY (source_id) REFERENCES data_source(id),
  KEY idx_raw_hash (payload_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS facility_change_history (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_id BIGINT NOT NULL,
  source_id BIGINT NULL,
  change_type VARCHAR(40) NOT NULL,
  before_json JSON NULL,
  after_json JSON NULL,
  review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  reviewed_by VARCHAR(100) NULL,
  reviewed_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_change_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id),
  CONSTRAINT fk_change_source FOREIGN KEY (source_id) REFERENCES data_source(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS user_feedback (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_id BIGINT NULL,
  station_id BIGINT NULL,
  feedback_type VARCHAR(40) NOT NULL,
  content VARCHAR(2000) NULL,
  contact_optional VARCHAR(200) NULL,
  review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_feedback_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id),
  CONSTRAINT fk_feedback_station FOREIGN KEY (station_id) REFERENCES metro_station(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
