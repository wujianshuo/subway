"""按 OpenStreetMap 广州地铁2号线路线关系采集周边公共厕所候选。

OSM Wiki 记载广州地铁2号线的路线关系 ID 为 3244073。
该采集器先从线路关系成员节点匹配站点，再按每站周边半径查询 amenity=toilets。
如果关系数据不能匹配足够站点，会终止，不会退化到全广州大范围抓取。
所有结果仅进入原始候选区，不能直接作为地铁站内厕所或导航点。
"""
from __future__ import annotations

import math
import re
import time
from typing import Any, Dict, List, Optional

import requests

OVERPASS_URL = "https://overpass-api.de/api/interpreter"
LINE_RELATION_ID = 3244073
SEARCH_RADIUS_METERS = 450

STATIONS = [
    ("GZ2-001", "广州南站"), ("GZ2-002", "石壁"), ("GZ2-003", "会江"),
    ("GZ2-004", "南浦"), ("GZ2-005", "洛溪"), ("GZ2-006", "南洲"),
    ("GZ2-007", "东晓南"), ("GZ2-008", "江泰路"), ("GZ2-009", "昌岗"),
    ("GZ2-010", "江南西"), ("GZ2-011", "市二宫"), ("GZ2-012", "海珠广场"),
    ("GZ2-013", "公园前"), ("GZ2-014", "纪念堂"), ("GZ2-015", "越秀公园"),
    ("GZ2-016", "广州火车站"), ("GZ2-017", "三元里"), ("GZ2-018", "飞翔公园"),
    ("GZ2-019", "白云公园"), ("GZ2-020", "白云文化广场"), ("GZ2-021", "萧岗"),
    ("GZ2-022", "江夏"), ("GZ2-023", "黄边"), ("GZ2-024", "嘉禾望岗"),
]

ALIASES = {
    "广州南站": ["广州南站", "Guangzhou South Railway Station"],
    "石壁": ["石壁", "Shibi"], "会江": ["会江", "Huijiang"],
    "南浦": ["南浦", "Nanpu"], "洛溪": ["洛溪", "Luoxi"],
    "南洲": ["南洲", "Nanzhou"], "东晓南": ["东晓南", "Dongxiaonan"],
    "江泰路": ["江泰路", "Jiangtai Road"], "昌岗": ["昌岗", "Changgang"],
    "江南西": ["江南西", "Jiangnanxi"], "市二宫": ["市二宫", "The 2nd Workers' Cultural Palace"],
    "海珠广场": ["海珠广场", "Haizhu Square"], "公园前": ["公园前", "Gongyuanqian"],
    "纪念堂": ["纪念堂", "Sun Yat-sen Memorial Hall"], "越秀公园": ["越秀公园", "Yuexiu Park"],
    "广州火车站": ["广州火车站", "Guangzhou Railway Station"], "三元里": ["三元里", "Sanyuanli"],
    "飞翔公园": ["飞翔公园", "Feixiang Park"], "白云公园": ["白云公园", "Baiyun Park"],
    "白云文化广场": ["白云文化广场", "Baiyun Culture Square"], "萧岗": ["萧岗", "Xiaogang", "Xiao-gang"],
    "江夏": ["江夏", "Jiangxia"], "黄边": ["黄边", "Huangbian"],
    "嘉禾望岗": ["嘉禾望岗", "Jiahewanggang"],
}


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    radius = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dlat = math.radians(lat2 - lat1)
    dlon = math.radians(lon2 - lon1)
    a = math.sin(dlat / 2.0) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dlon / 2.0) ** 2
    return 2.0 * radius * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))


class OsmLine2RouteCollector:
    source_code = "OSM_GZ_METRO_LINE2_TOILETS"

    def __init__(self, endpoint: str = OVERPASS_URL, timeout: int = 120, radius_m: int = SEARCH_RADIUS_METERS,
                 user_agent: str = "Metro2ToiletFinder/0.4 (educational project; OSM ODbL attribution)"):
        self.endpoint = endpoint
        self.timeout = timeout
        self.radius_m = radius_m
        self.user_agent = user_agent
        self.session = requests.Session()
        self.session.headers.update({"User-Agent": user_agent, "Accept": "application/json"})

    def build_station_query(self) -> str:
        names = sorted({name for _, station in STATIONS for name in ALIASES[station]}, key=len, reverse=True)
        regex = "|".join(re.escape(name) for name in names)
        return "\n".join([
            "[out:json][timeout:60];",
            "relation({})->.line;".format(LINE_RELATION_ID),
            'node(r.line)[name~"{}"];'.format(regex),
            "out body;",
        ])

    def match_station(self, tags: Dict[str, str]) -> Optional[str]:
        values = [str(tags.get("name", "")), str(tags.get("name:zh", "")), str(tags.get("name:zh-CN", ""))]
        for code, station in STATIONS:
            if any(alias == value for alias in ALIASES[station] for value in values if value):
                return code
        return None

    def fetch_station_points(self) -> List[Dict[str, Any]]:
        response = self.session.post(self.endpoint, data={"data": self.build_station_query()}, timeout=self.timeout)
        response.raise_for_status()
        elements = response.json().get("elements", [])
        points = []
        by_code = {}
        for item in elements:
            if item.get("type") != "node":
                continue
            tags = item.get("tags") or {}
            code = self.match_station(tags)
            if not code:
                continue
            point = {"station_code": code, "station_name": dict(STATIONS)[code],
                     "osm_id": item.get("id"), "lat": item.get("lat"), "lon": item.get("lon"),
                     "tags": tags}
            if not isinstance(point["lat"], (float, int)) or not isinstance(point["lon"], (float, int)):
                continue
            score = 2 if tags.get("public_transport") == "station" or tags.get("railway") == "station" else 1
            previous = by_code.get(code)
            if previous is None or score > previous["score"]:
                by_code[code] = {"score": score, "point": point}
        points = [item["point"] for item in by_code.values()]
        if len(points) < 18:
            raise RuntimeError("OSM线路关系只匹配到{}个2号线站点（至少需要18个），为避免错误空间匹配已停止。".format(len(points)))
        return points

    def build_toilet_query(self, station_points: List[Dict[str, Any]]) -> str:
        clauses = []
        for point in station_points:
            clauses.append('nwr(around:{},{},{} )["amenity"="toilets"];'.format(
                self.radius_m, point["lat"], point["lon"]))
        return "\n".join([
            "[out:json][timeout:90];",
            "(",
            "\n".join(clauses),
            ");",
            "out center tags;",
        ])

    def fetch(self) -> Dict[str, Any]:
        station_points = self.fetch_station_points()
        # 对公共Overpass服务礼貌限速，两次查询之间停顿，减少瞬时负载。
        time.sleep(1.0)
        response = self.session.post(self.endpoint, data={"data": self.build_toilet_query(station_points)}, timeout=self.timeout)
        response.raise_for_status()
        elements = response.json().get("elements", [])
        candidates = []
        seen = set()
        for item in elements:
            tags = item.get("tags") or {}
            if tags.get("amenity") != "toilets":
                continue
            center = item.get("center") or {}
            lat = item.get("lat", center.get("lat"))
            lon = item.get("lon", center.get("lon"))
            if not isinstance(lat, (float, int)) or not isinstance(lon, (float, int)):
                continue
            nearest = min(station_points, key=lambda p: haversine_m(float(lat), float(lon), float(p["lat"]), float(p["lon"])))
            distance = haversine_m(float(lat), float(lon), float(nearest["lat"]), float(nearest["lon"]))
            if distance > self.radius_m:
                continue
            osm_type = item.get("type")
            osm_id = item.get("id")
            external_id = "{}:{}".format(osm_type, osm_id)
            if external_id in seen:
                continue
            seen.add(external_id)
            candidates.append({
                "external_record_id": external_id,
                "source_code": self.source_code,
                "source_license": "ODbL-1.0",
                "attribution": "© OpenStreetMap contributors",
                "osm_type": osm_type,
                "osm_id": osm_id,
                "tags": tags,
                "station_code": nearest["station_code"],
                "station_name": nearest["station_name"],
                "distance_to_osm_station_m": round(distance, 1),
                "longitude_wgs84": float(lon),
                "latitude_wgs84": float(lat),
                "facility_type": "OSM_TOILET_POI_CANDIDATE",
                "verification_status": "PENDING_REVIEW",
                "is_user_displayable": False,
                "navigation_eligible": False,
            })
        return {"station_points": station_points, "candidates": candidates}
