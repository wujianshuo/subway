-- V0.5 站内照片与路线：媒体归档字段、路线发布状态与步骤楼层。

ALTER TABLE media_asset
  ADD COLUMN station_id BIGINT NULL COMMENT '所属站点',
  ADD COLUMN facility_id BIGINT NULL COMMENT '所属设施',
  ADD COLUMN route_id BIGINT NULL COMMENT '所属路线',
  ADD COLUMN original_name VARCHAR(300) NULL COMMENT '上传原始文件名',
  ADD COLUMN mime_type VARCHAR(80) NULL,
  ADD COLUMN file_size BIGINT NULL,
  ADD COLUMN image_width INT NULL,
  ADD COLUMN image_height INT NULL,
  ADD COLUMN exif_removed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已清理EXIF',
  ADD COLUMN privacy_reviewed_by VARCHAR(100) NULL,
  ADD COLUMN privacy_reviewed_at DATETIME NULL,
  ADD COLUMN privacy_note VARCHAR(500) NULL COMMENT '隐私处理说明，例如已模糊人脸';

CREATE INDEX idx_media_facility ON media_asset (facility_id, privacy_review_status);
CREATE INDEX idx_media_route ON media_asset (route_id);

ALTER TABLE facility_route
  ADD COLUMN route_type VARCHAR(30) NULL COMMENT 'IN_STATION/TO_STATION',
  ADD COLUMN end_point_desc VARCHAR(500) NULL COMMENT '终点说明',
  ADD COLUMN published_at DATETIME NULL,
  ADD COLUMN created_by VARCHAR(100) NULL,
  ADD COLUMN updated_by VARCHAR(100) NULL;

ALTER TABLE facility_route_step
  ADD COLUMN floor_desc VARCHAR(100) NULL COMMENT '该步骤所在楼层',
  ADD COLUMN step_note VARCHAR(500) NULL COMMENT '补充提示';

CREATE INDEX idx_route_facility_status ON facility_route (facility_id, route_status);
