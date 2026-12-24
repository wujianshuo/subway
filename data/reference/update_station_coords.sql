SET NAMES utf8mb4;

UPDATE metro_station SET longitude=113.289243, latitude=23.23746, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 嘉禾望岗(地铁站)' WHERE station_code='GZ2-024';
UPDATE metro_station SET longitude=113.287376, latitude=23.221645, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 黄边(地铁站)' WHERE station_code='GZ2-023';
UPDATE metro_station SET longitude=113.283451, latitude=23.211301, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 江夏(地铁站)' WHERE station_code='GZ2-022';
UPDATE metro_station SET longitude=113.280697, latitude=23.19858, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 萧岗(地铁站)' WHERE station_code='GZ2-021';
UPDATE metro_station SET longitude=113.275602, latitude=23.189574, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 白云文化广场(地铁站)' WHERE station_code='GZ2-020';
UPDATE metro_station SET longitude=113.270966, latitude=23.181613, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 白云公园(地铁站)' WHERE station_code='GZ2-019';
UPDATE metro_station SET longitude=113.263635, latitude=23.168833, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 飞翔公园(地铁站)' WHERE station_code='GZ2-018';
UPDATE metro_station SET longitude=113.256851, latitude=23.159402, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 三元里(地铁站)' WHERE station_code='GZ2-017';
UPDATE metro_station SET longitude=113.256512, latitude=23.148339, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 广州火车站(地铁站)' WHERE station_code='GZ2-016';
UPDATE metro_station SET longitude=113.261503, latitude=23.139768, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 越秀公园(地铁站)' WHERE station_code='GZ2-015';
UPDATE metro_station SET longitude=113.263413, latitude=23.132701, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 纪念堂(地铁站)' WHERE station_code='GZ2-014';
UPDATE metro_station SET longitude=113.264183, latitude=23.125419, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 公园前(地铁站)' WHERE station_code='GZ2-013';
UPDATE metro_station SET longitude=113.265802, latitude=23.115234, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 海珠广场(地铁站)' WHERE station_code='GZ2-012';
UPDATE metro_station SET longitude=113.26989, latitude=23.105996, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 市二宫(地铁站)' WHERE station_code='GZ2-011';
UPDATE metro_station SET longitude=113.273918, latitude=23.097214, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 江南西(地铁站)' WHERE station_code='GZ2-010';
UPDATE metro_station SET longitude=113.277109, latitude=23.090093, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 昌岗(地铁站)' WHERE station_code='GZ2-009';
UPDATE metro_station SET longitude=113.28057, latitude=23.082231, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 江泰路(地铁站)' WHERE station_code='GZ2-008';
UPDATE metro_station SET longitude=113.294174, latitude=23.071333, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 东晓南(地铁站)' WHERE station_code='GZ2-007';
UPDATE metro_station SET longitude=113.297449, latitude=23.064732, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 南洲(地铁站)' WHERE station_code='GZ2-006';
UPDATE metro_station SET longitude=113.298665, latitude=23.042896, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 洛溪(地铁站)' WHERE station_code='GZ2-005';
UPDATE metro_station SET longitude=113.293154, latitude=23.032929, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 南浦(地铁站)' WHERE station_code='GZ2-004';
UPDATE metro_station SET longitude=113.286394, latitude=23.013047, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 会江(地铁站)' WHERE station_code='GZ2-003';
UPDATE metro_station SET longitude=113.277964, latitude=22.994136, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 石壁(地铁站)' WHERE station_code='GZ2-002';
UPDATE metro_station SET longitude=113.26981, latitude=22.988771, coordinate_system='GCJ02', data_status='VERIFIED', source_note='高德POI: 广州南站(地铁站)' WHERE station_code='GZ2-001';

SELECT station_code, station_name, longitude, latitude FROM metro_station ORDER BY station_order;
