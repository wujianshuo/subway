-- V0.5 设施明细字段：男女厕位说明、母婴室位置、开放时间、停用信息。
-- 母婴室有无仍使用 has_mother_baby（NULL=未核实），不另建重复的三态字段。

ALTER TABLE metro_facility
  ADD COLUMN male_facility_desc VARCHAR(300) NULL COMMENT '男厕设施说明，未经核实保持NULL',
  ADD COLUMN female_facility_desc VARCHAR(300) NULL COMMENT '女厕设施说明，未经核实保持NULL',
  ADD COLUMN mother_baby_location_desc VARCHAR(500) NULL COMMENT '母婴室位置说明',
  ADD COLUMN accessible_location_desc VARCHAR(500) NULL COMMENT '无障碍设施位置说明',
  ADD COLUMN open_time_desc VARCHAR(300) NULL COMMENT '开放时间说明',
  ADD COLUMN nav_target_note VARCHAR(500) NULL COMMENT '导航提示，例如先导航到出入口再按站内路线寻找',
  ADD COLUMN deactivated_at DATETIME NULL COMMENT '停用时间',
  ADD COLUMN deactivate_reason VARCHAR(500) NULL COMMENT '停用或撤销原因';
