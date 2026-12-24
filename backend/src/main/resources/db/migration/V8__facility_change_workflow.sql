-- V0.5 设施变更审批：修改/停用申请、审核意见、生效时间与失败原因。
-- 复用 facility_change_history，避免再建一张结构相同的审批表。

ALTER TABLE facility_change_history
  ADD COLUMN applicant VARCHAR(100) NULL COMMENT '变更申请人',
  ADD COLUMN applied_at DATETIME NULL COMMENT '变更实际生效时间',
  ADD COLUMN request_reason VARCHAR(1000) NULL COMMENT '申请人填写的变更理由',
  ADD COLUMN review_note VARCHAR(1000) NULL COMMENT '审核意见或发布失败原因',
  ADD COLUMN station_id BIGINT NULL COMMENT '冗余站点编号，便于按站查询变更';

UPDATE facility_change_history h
  JOIN metro_facility f ON f.id = h.facility_id
  SET h.station_id = f.station_id
  WHERE h.station_id IS NULL;

CREATE INDEX idx_change_review_status ON facility_change_history (review_status, created_at);
CREATE INDEX idx_change_station ON facility_change_history (station_id, created_at);
