-- V12：小红书人工摘录线索来源登记（合规口径见 docs/22）
-- 只登记"人工摘录"用途，明确禁止自动采集。

SET @src_exists = (SELECT COUNT(*) FROM data_source WHERE source_code = 'XIAOHONGSHU_MANUAL');
SET @ddl = IF(@src_exists = 0,
  'INSERT INTO data_source (source_code, source_name, source_type, source_url, access_method, permission_status, reuse_license, enabled, notes, access_frequency, storage_allowed, display_allowed, redistribution_allowed, attribution_requirement, auto_collect_allowed) VALUES (''XIAOHONGSHU_MANUAL'', ''小红书用户反馈（人工摘录）'', ''SOCIAL_MANUAL'', ''https://www.xiaohongshu.com'', ''MANUAL_CLUE_TRANSCRIPTION'', ''APPROVED'', ''仅允许摘录与地铁站厕所直接相关的线索要点；不整段转载原文；署名需注明来源、链接与摘录日期。'', 0, ''人工浏览摘录，不做自动抓取。原内容归原作者与平台所有，本项目仅用于核实线索。'', ''MANUAL'', ''ALLOWED'', ''ALLOWED'', ''NOT_ALLOWED'', ''注明小红书用户反馈（人工摘录）+ 原文链接 + 摘录日期'', ''NOT_ALLOWED'')',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
