USE metro2_toilet;
INSERT INTO metro_line (line_code, line_name, city_name, status)
VALUES ('GZ-METRO-2', '广州地铁2号线', '广州', 'ACTIVE')
ON DUPLICATE KEY UPDATE line_name=VALUES(line_name);

INSERT INTO data_source (source_code, source_name, source_type, source_url, access_method, permission_status, enabled, notes)
VALUES
('STATION_LIST_REFERENCE_2026', '2026年公开线路站点列表（候选基准）', 'REFERENCE', 'https://ditu.amap.com/ssr/subway/guangzhou-4401', 'MANUAL_REFERENCE', 'PENDING_REVIEW', 0, '仅用于初始化站点名称候选项；发布前应与广州地铁官方最新线路图核对；未导入地图坐标及厕所数据。')
ON DUPLICATE KEY UPDATE source_name=VALUES(source_name);

SET @line_id = (SELECT id FROM metro_line WHERE line_code='GZ-METRO-2');
INSERT INTO metro_station (line_id, station_code, station_name, station_order, data_status, source_note) VALUES
(@line_id,'GZ2-001','广州南站',1,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-002','石壁',2,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-003','会江',3,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-004','南浦',4,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-005','洛溪',5,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-006','南洲',6,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-007','东晓南',7,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-008','江泰路',8,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-009','昌岗',9,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-010','江南西',10,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-011','市二宫',11,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-012','海珠广场',12,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-013','公园前',13,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-014','纪念堂',14,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-015','越秀公园',15,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-016','广州火车站',16,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-017','三元里',17,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-018','飞翔公园',18,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-019','白云公园',19,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-020','白云文化广场',20,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-021','萧岗',21,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-022','江夏',22,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-023','黄边',23,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验'),
(@line_id,'GZ2-024','嘉禾望岗',24,'PENDING_OFFICIAL_VERIFICATION','站名候选清单；需与广州地铁官方最新资料核验')
ON DUPLICATE KEY UPDATE station_name=VALUES(station_name), station_order=VALUES(station_order);
