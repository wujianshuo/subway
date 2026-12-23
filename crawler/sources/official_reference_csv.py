"""导入已人工转录的广州地铁公开PDF原始候选记录。

本模块不把记录直接变成面向用户的厕所设施，也不推断类别、状态或坐标。
"""
from __future__ import annotations

import csv
from pathlib import Path
from typing import Any

from crawler.pipeline.validation import validate_reference_row


class OfficialReferenceCsvCollector:
    source_code = "GZ_METRO_TOILET_GUIDE_2025"

    def __init__(self, file_path: str | Path):
        self.file_path = Path(file_path)

    def fetch(self) -> list[dict[str, Any]]:
        if not self.file_path.exists():
            raise FileNotFoundError(f"找不到来源候选CSV: {self.file_path}")
        with self.file_path.open("r", encoding="utf-8-sig", newline="") as handle:
            rows = list(csv.DictReader(handle))
        if not rows:
            raise ValueError("来源候选CSV为空")
        return rows

    def normalize(self, raw_record: dict[str, Any]) -> dict[str, Any]:
        normalized = {
            "station_code": str(raw_record.get("station_code", "")).strip(),
            "station_name": str(raw_record.get("station_name", "")).strip(),
            "source_document_date": str(raw_record.get("source_document_date", "")).strip(),
            "pdf_page_index": str(raw_record.get("pdf_page_index", "")).strip(),
            "raw_table_text": str(raw_record.get("raw_table_text", "")).strip(),
            "review_status": str(raw_record.get("review_status", "")).strip(),
            "notes": str(raw_record.get("notes", "")).strip(),
            "source_url": "https://www.gz.gov.cn/attachment/7/7792/7792257/10198995.pdf",
            "source_title": "广州地铁《卫生间、母婴室和AED信息》",
            "source_published_at": "2025-01",
            "extraction_method": "manual_transcription_from_public_pdf_text_and_page_images",
            "coordinates": None,
            "facility_type": None,
            "is_user_displayable": False,
        }
        errors = validate_reference_row(normalized)
        if errors:
            raise ValueError(f"站点 {normalized.get('station_name')} 校验失败: {'; '.join(errors)}")
        return normalized

    def collect(self) -> list[dict[str, Any]]:
        return [self.normalize(row) for row in self.fetch()]
