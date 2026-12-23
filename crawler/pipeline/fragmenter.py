"""将站点级混合原始文本切分为待人工审核片段，不推断设施类别。"""
from __future__ import annotations

import re
from typing import Any

_SEPARATOR = re.compile(r"[；;]\s*")


def split_location_fragments(raw_text: str) -> list[str]:
    """按原文中的分号切片；不改写、不分类、不生成坐标。"""
    if not isinstance(raw_text, str):
        raise TypeError("raw_text 必须是字符串")
    return [part.strip() for part in _SEPARATOR.split(raw_text) if part.strip()]


def build_fragment_rows(record: dict[str, Any]) -> list[dict[str, Any]]:
    required = ("station_code", "station_name", "raw_table_text")
    missing = [name for name in required if not str(record.get(name) or "").strip()]
    if missing:
        raise ValueError(f"原始记录缺少必要字段：{', '.join(missing)}")

    fragments = split_location_fragments(str(record["raw_table_text"]))
    rows: list[dict[str, Any]] = []
    for index, fragment in enumerate(fragments, start=1):
        if len(fragment) > 1500:
            raise ValueError(
                f"{record['station_name']} 第{index}个片段超过1500字，请人工检查原始资料"
            )
        rows.append({
            "station_code": str(record["station_code"]).strip(),
            "station_name": str(record["station_name"]).strip(),
            "source_document_date": str(record.get("source_document_date") or "").strip(),
            "pdf_page_index": str(record.get("pdf_page_index") or "").strip(),
            "fragment_no": index,
            "raw_text": fragment,
            "proposed_facility_type": "UNCLASSIFIED",
            "review_status": "PENDING_REVIEW",
            "facility_type_inferred": False,
            "coordinates": None,
        })
    return rows
