"""采集数据的基础校验。只校验，不推测缺失信息。"""
from __future__ import annotations

from typing import Any

REQUIRED_REFERENCE_FIELDS = {
    "station_code",
    "station_name",
    "source_document_date",
    "pdf_page_index",
    "raw_table_text",
    "review_status",
}


def validate_reference_row(row: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    missing = REQUIRED_REFERENCE_FIELDS - set(row)
    if missing:
        errors.append(f"缺少字段: {', '.join(sorted(missing))}")
        return errors

    for field in ("station_code", "station_name", "raw_table_text"):
        if not str(row.get(field) or "").strip():
            errors.append(f"{field} 不能为空")

    page = str(row.get("pdf_page_index", "")).strip()
    if not page.isdigit():
        errors.append("pdf_page_index 必须是从0开始的整数")

    if row.get("review_status") != "NEEDS_VISUAL_REVIEW":
        errors.append("公开PDF候选记录必须先标记为 NEEDS_VISUAL_REVIEW")

    # 严禁把未经核实的文字记录伪装成经纬度。
    forbidden = {"longitude", "latitude", "amap_longitude", "amap_latitude"}
    present = forbidden.intersection(row)
    if present:
        errors.append(f"原始候选CSV不应包含未核实坐标字段: {', '.join(sorted(present))}")

    return errors


def validate_osm_element(element: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    if element.get("type") not in {"node", "way", "relation"}:
        errors.append("OSM element type 必须为 node/way/relation")
    if not isinstance(element.get("id"), int):
        errors.append("OSM element id 必须为整数")
    tags = element.get("tags") or {}
    if tags.get("amenity") != "toilets":
        errors.append("只接受 amenity=toilets 的 OSM 记录")
    center = element.get("center") or {}
    has_node_coords = isinstance(element.get("lat"), (float, int)) and isinstance(element.get("lon"), (float, int))
    has_center_coords = isinstance(center.get("lat"), (float, int)) and isinstance(center.get("lon"), (float, int))
    if not (has_node_coords or has_center_coords):
        errors.append("OSM 记录缺少可用坐标")
    return errors
