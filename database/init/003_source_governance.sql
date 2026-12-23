USE metro2_toilet;

-- 来源治理：明确访问频率、存储/展示/再分发授权与署名要求。
ALTER TABLE data_source
  ADD COLUMN access_frequency VARCHAR(40) NULL COMMENT '允许访问频率或更新频率',
  ADD COLUMN storage_allowed VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN' COMMENT '是否允许存储',
  ADD COLUMN display_allowed VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN' COMMENT '是否允许展示',
  ADD COLUMN redistribution_allowed VARCHAR(30) NOT NULL DEFAULT 'UNKNOWN' COMMENT '是否允许再分发',
  ADD COLUMN attribution_requirement VARCHAR(500) NULL COMMENT '署名要求',
  ADD COLUMN last_checked_at DATETIME NULL COMMENT '许可/来源最近核验时间',
  ADD COLUMN last_success_at DATETIME NULL COMMENT '最近成功采集时间';

-- 同一来源内，同一个外部记录只保留一个当前原始快照；后续变化应通过变更历史/版本记录管理。
ALTER TABLE crawl_raw_record
  ADD UNIQUE KEY uk_source_external_record (source_id, external_record_id);
