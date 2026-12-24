-- V0.5 乘客纠错：处理人、处理结论与页面上下文。联系方式沿用 contact_optional。

ALTER TABLE user_feedback
  ADD COLUMN page_context VARCHAR(300) NULL COMMENT '提交时所在页面与站点，便于定位',
  ADD COLUMN client_info VARCHAR(200) NULL COMMENT '浏览器类型摘要，不记录完整UA以外的设备标识',
  ADD COLUMN handled_by VARCHAR(100) NULL COMMENT '处理人',
  ADD COLUMN handled_at DATETIME NULL,
  ADD COLUMN handle_note VARCHAR(1000) NULL COMMENT '处理说明';

CREATE INDEX idx_feedback_status_created ON user_feedback (review_status, created_at);
