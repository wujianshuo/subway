"""OpenStreetMap Overpass 候选厕所采集器。

默认不开启网络请求。调用方必须显式提供小范围 WGS84 bbox，并确保产品已
落实 ODbL 署名、共享及数据分层策略。OSM 记录只进入候选/待审核区。
"""
from __future__ import annotations

import requests
from typing import Any

from crawler.pipeline.validation import validate_osm_element


class OsmOverpassCollector:
    source_code = "OPENSTREETMAP_OVERPASS"
    DEFAULT_ENDPOINT = "https://overpass-api.de/api/interpreter"

    def __init__(
        self,
        bbox: tuple[float, float, float, float],
        endpoint: str | None = None,
        user_agent: str = "Metro2ToiletFinder/0.2 (educational project; contact: project-maintainer)",
        timeout: int = 60,
    ):
        if len(bbox) != 4:
            raise ValueError("bbox 格式必须为 (south, west, north, east)")
        south, west, north, east = bbox
        if not (-90 <= south < north <= 90 and -180 <= west < east <= 180):
            raise ValueError("bbox 范围不合法")
        self.bbox = bbox
        self.endpoint = endpoint or self.DEFAULT_ENDPOINT
        self.user_agent = user_agent
        self.timeout = timeout

    def build_query(self) -> str:
        south, west, north, east = self.bbox
        return (
            "[out:json][timeout:45];\n"
            "(\n"
            f'  node["amenity"="toilets"]({south},{west},{north},{east});\n'
            f'  way["amenity"="toilets"]({south},{west},{north},{east});\n'
            f'  relation["amenity"="toilets"]({south},{west},{north},{east});\n'
            ");\n"
            "out center tags;"
        )

    def fetch(self) -> list[dict[str, Any]]:
        response = requests.post(
            self.endpoint,
            data={"data": self.build_query()},
            headers={"User-Agent": self.user_agent},
            timeout=self.timeout,
        )
        response.raise_for_status()
        body = response.json()
        elements = body.get("elements", [])
        if not isinstance(elements, list):
            raise ValueError("Overpass 返回数据结构异常")
        return elements

    def normalize(self, element: dict[str, Any]) -> dict[str, Any]:
        errors = validate_osm_element(element)
        if errors:
            raise ValueError(f"OSM {element.get('type')}/{element.get('id')} 校验失败: {'; '.join(errors)}")
        center = element.get("center") or {}
        lat = element.get("lat", center.get("lat"))
        lon = element.get("lon", center.get("lon"))
        tags = element.get("tags") or {}
        return {
            "external_record_id": f"{element['type']}/{element['id']}",
            "source_code": self.source_code,
            "source_license": "ODbL-1.0",
            "attribution": "© OpenStreetMap contributors",
            "osm_type": element["type"],
            "osm_id": element["id"],
            "tags": tags,
            "longitude_wgs84": float(lon),
            "latitude_wgs84": float(lat),
            "facility_type": "TOILET_CANDIDATE",
            "verification_status": "PENDING_REVIEW",
            "is_user_displayable": False,
        }

    def collect(self) -> list[dict[str, Any]]:
        return [self.normalize(item) for item in self.fetch()]
