-- V16 数据治理：撤下用随机坐标冒充"已核实"的设施。
--
-- 现状：data/reference/import_full_v2.sql 与 realign_toilet_targets.sql 把官方 2025-01 资料
-- 直接写成 verification_status=VERIFIED、status=ACTIVE 的正式设施，并用
-- metro_station 坐标 + RAND() 偏移生成导航点，同时把 facility_navigation_target.verified 置 1。
-- 该来源自己的许可说明写着"历史资料候选，只供本地研究和人工核实，不得据此导航"。
--
-- 处理：不删除任何文字资料。把这些设施退回待核实，导航目标改为不可导航，
-- 并把它们补写进 facility_source_candidate 作为待核实线索。原值先备份到 *_v050_backup 表。

CREATE TABLE IF NOT EXISTS metro_facility_v050_backup AS
  SELECT * FROM metro_facility WHERE facility_code LIKE 'FAC-GZ2-%';

CREATE TABLE IF NOT EXISTS facility_nav_target_v050_backup AS
  SELECT nt.* FROM facility_navigation_target nt
  JOIN metro_facility f ON f.id = nt.facility_id
  WHERE f.facility_code LIKE 'FAC-GZ2-%';

-- 1) 补写历史候选线索（没有坐标，不可导航）。
INSERT INTO facility_source_candidate (
    candidate_code, station_id, candidate_type, candidate_name, location_desc, source_id,
    source_document_date, source_pdf_page_index, source_legend, source_note,
    verification_status, current_status, is_navigation_eligible)
SELECT
    f.facility_code, f.station_id,
    CASE f.facility_type
      WHEN 'MOTHER_BABY_ROOM' THEN 'MOTHER_BABY_ROOM' WHEN 'STATION_TOILET' THEN 'STATION_TOILET'
      WHEN 'OUTSIDE_PUBLIC_TOILET' THEN 'OUTSIDE_PUBLIC_TOILET'
      WHEN 'OUTSIDE_COMMERCIAL_TOILET' THEN 'OUTSIDE_COMMERCIAL_TOILET'
      ELSE 'STATION_TOILET'
    END,
    f.facility_name, COALESCE(f.location_desc, f.facility_name), COALESCE(f.source_id, 5),
    '2025-01', 0, '从 V0.5 正式设施退回的历史候选',
    '由 import_full_v2.sql 导入，坐标为脚本生成，需现场核实',
    'PENDING_FIELD_VERIFICATION', 'HISTORICAL_REFERENCE', 0
FROM metro_facility f
WHERE f.facility_code LIKE 'FAC-GZ2-%'
  AND NOT EXISTS (
    SELECT 1 FROM facility_source_candidate c WHERE c.candidate_code = f.facility_code
  );

-- 2) 导航目标改为不可导航。
UPDATE facility_navigation_target nt
JOIN metro_facility f ON f.id = nt.facility_id
SET nt.verified = 0,
    nt.nav_eligibility = 'NOT_NAVIGABLE',
    nt.precision_level = COALESCE(NULLIF(nt.precision_level, ''), 'SIMULATED'),
    nt.eligibility_note = '脚本生成的模拟坐标，未经现场核实，禁止导航'
WHERE f.facility_code LIKE 'FAC-GZ2-%'
  AND (nt.verified = 1 OR nt.precision_level = 'SIMULATED');

-- 3) 设施退回待核实，保留文字资料。
UPDATE metro_facility f
SET f.verification_status = 'PENDING',
    f.verification_note = CONCAT(COALESCE(f.verification_note, ''),
        '；V16 撤销：原记录由脚本导入并生成模拟坐标，未经现场核实，退回待核实'),
    f.last_verified_at = NULL,
    f.nav_target_note = '位置资料来自 2025 年 1 月公开信息，坐标未核实，不提供地图导航'
WHERE f.facility_code LIKE 'FAC-GZ2-%'
  AND f.verification_status = 'VERIFIED';
