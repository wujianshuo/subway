-- V16 回滚脚本（人工执行，不在 Flyway 里自动跑）。
--
-- 适用：确认 V16 的降级处理有误，需要把 41 条设施恢复成降级前的状态。
-- 执行前先备份：
--   docker exec metro2-toilet-mysql mysqldump -umetro2_app -p metro2_toilet metro_facility 
--     facility_navigation_target > metro_facility_before_rollback.sql
--
-- 注意：回滚会把脚本生成的模拟坐标重新标记为"已核实、可导航"，
-- 只在确实完成现场核实并更新了坐标之后才建议使用，否则等于重新引入假数据。

START TRANSACTION;

UPDATE metro_facility f
JOIN metro_facility_v050_backup bk ON bk.id = f.id
SET f.verification_status = bk.verification_status,
    f.status = bk.status,
    f.verification_note = bk.verification_note,
    f.last_verified_at = bk.last_verified_at,
    f.nav_target_note = bk.nav_target_note;

UPDATE facility_navigation_target nt
JOIN facility_nav_target_v050_backup bk ON bk.id = nt.id
SET nt.verified = bk.verified,
    nt.precision_level = bk.precision_level,
    nt.longitude = bk.longitude,
    nt.latitude = bk.latitude,
    nt.verification_note = bk.verification_note,
    nt.nav_eligibility = 'VERIFIED_ENTRANCE',
    nt.eligibility_note = '按回滚脚本恢复为降级前状态';

-- 回滚后如需清掉 V16 补写的候选线索，取消下面这行注释再执行。
-- DELETE FROM facility_source_candidate WHERE candidate_code LIKE 'FAC-GZ2-%';

COMMIT;
