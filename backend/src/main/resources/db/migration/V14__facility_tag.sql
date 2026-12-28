-- V14 设施标签表。
--
-- 背景：一个厕所可能同时是母婴室、无障碍卫生间和第三卫生间，metro_facility 上的单一
-- facility_type 与 toilet_gender 无法表达多标签，toilet_gender 至今也没有任何后台写入入口。
--
-- 边界：本表只记录人工核实或后台明确录入的标签。系统不再从设施名称、地址文本里猜男女厕，
-- 猜不出来的设施保持无标签，乘客端显示"类型待核实"，不进入男厕、女厕、母婴室筛选结果。

CREATE TABLE IF NOT EXISTS facility_tag (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  facility_id BIGINT NOT NULL,
  tag_code VARCHAR(40) NOT NULL,
  tag_source VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
  evidence_note VARCHAR(500) NULL,
  created_by VARCHAR(100) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_facility_tag_facility FOREIGN KEY (facility_id) REFERENCES metro_facility(id),
  UNIQUE KEY uk_facility_tag (facility_id, tag_code),
  KEY idx_facility_tag_code (tag_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 允许的标签编码在此固化，避免后台随手写入拼错的值。
CREATE TABLE IF NOT EXISTS facility_tag_dictionary (
  tag_code VARCHAR(40) PRIMARY KEY,
  tag_label VARCHAR(40) NOT NULL,
  sort_order INT NOT NULL DEFAULT 0,
  description VARCHAR(300) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO facility_tag_dictionary (tag_code, tag_label, sort_order, description) VALUES
  ('MALE_TOILET', '男厕', 10, '明确提供男性厕位'),
  ('FEMALE_TOILET', '女厕', 20, '明确提供女性厕位'),
  ('BABY_CARE_ROOM', '母婴室', 30, '配有哺乳或换尿设施的母婴室'),
  ('ACCESSIBLE_TOILET', '无障碍卫生间', 40, '可供轮椅使用者使用的无障碍卫生间'),
  ('FAMILY_TOILET', '第三卫生间', 50, '家庭卫生间或第三卫生间')
ON DUPLICATE KEY UPDATE tag_label = VALUES(tag_label);