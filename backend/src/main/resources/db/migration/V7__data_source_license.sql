-- V0.5 数据来源授权登记补全：自动采集许可、核验人与核验依据。
-- “最近核验时间”沿用 V3 的 last_checked_at 字段，不重复建列。

ALTER TABLE data_source
  ADD COLUMN auto_collect_allowed VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN' COMMENT '是否允许自动采集：ALLOWED/NOT_ALLOWED/UNKNOWN',
  ADD COLUMN license_reviewed_by VARCHAR(100) NULL COMMENT '许可核验人',
  ADD COLUMN license_review_evidence VARCHAR(1000) NULL COMMENT '核验依据：网址、文件名、截图或纸质记录';

-- 人工实地调查来源：本项目自己的采集成果，是发布真实厕所数据的合法入口。
INSERT INTO data_source
  (source_code, source_name, source_type, source_url, access_method, permission_status, reuse_license, enabled, notes,
   auto_collect_allowed, storage_allowed, display_allowed, redistribution_allowed, attribution_requirement,
   license_reviewed_by, license_review_evidence)
VALUES
  ('FIELD_SURVEY_OWN', '本项目人工实地调查记录', 'FIELD_SURVEY', NULL, 'MANUAL_FIELD_SURVEY', 'APPROVED',
   '本项目自行采集，著作权归项目方；对外展示需注明来源为人工实地调查及核实日期。', 1,
   '仅由现场核实人员提交、后台审核通过后写入正式设施；不接受未经核实的自动填充。',
   'NOT_ALLOWED', 'ALLOWED', 'ALLOWED', 'ALLOWED', '注明来源与核实日期',
   NULL, '实地调查记录单')
ON DUPLICATE KEY UPDATE source_name=VALUES(source_name);
