-- V15 导航资格。把"这个点能不能导航过去"从布尔字段升级为明确的四级判定。
--
-- 背景：原实现只有 verified 一个布尔位，高德兴趣点一律 navigationEligible=true，
-- 商场中心点也被当作可导航的厕所入口。
--
-- VERIFIED_ENTRANCE   本系统现场核实过的厕所入口，可精准导航。
-- POI_REFERENCE_ONLY  第三方地图标注的公共厕所，可导航到标注点，但界面必须注明是地图标注而非已核实入口。
-- BUILDING_CANDIDATE  商场等建筑内的厕所线索，位置只知道在楼里，不得作为厕所导航目标。
-- NOT_NAVIGABLE       没有可靠坐标或未核实，禁止导航。

ALTER TABLE facility_navigation_target
  ADD COLUMN nav_eligibility VARCHAR(30) NOT NULL DEFAULT 'NOT_NAVIGABLE'
    COMMENT '导航资格：VERIFIED_ENTRANCE / POI_REFERENCE_ONLY / BUILDING_CANDIDATE / NOT_NAVIGABLE',
  ADD COLUMN eligibility_note VARCHAR(300) NULL COMMENT "资格判定依据";

-- 已有的库内导航目标：只有现场核实过的精度等级才算 VERIFIED_ENTRANCE。
-- SIMULATED 是脚本随机生成的坐标，一律置为 NOT_NAVIGABLE。
UPDATE facility_navigation_target
   SET nav_eligibility = CASE
         WHEN verified = 1 AND precision_level IN ('FIELD', 'SURVEY', 'GPS', 'PHOTO')
           THEN 'VERIFIED_ENTRANCE'
         ELSE 'NOT_NAVIGABLE'
       END,
       eligibility_note = CASE
         WHEN verified = 1 AND precision_level IN ('FIELD', 'SURVEY', 'GPS', 'PHOTO')
           THEN '已现场核实的厕所入口'
         WHEN precision_level = 'SIMULATED'
           THEN '脚本生成的模拟坐标，不能作为导航目标'
         ELSE '未完成核实'
       END;

ALTER TABLE facility_navigation_target ADD KEY idx_target_eligibility (nav_eligibility);