"""将官方PDF转录原始记录拆成可审核片段。

用法：
  python -m crawler.prepare_review_fragments --dry-run
  python -m crawler.prepare_review_fragments --apply

--apply 要求先执行 database/init/004_fragment_review_workflow.sql，
并且已经运行 import_official_reference --apply。
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from crawler.pipeline.fragmenter import build_fragment_rows
from crawler.sources.official_reference_csv import OfficialReferenceCsvCollector

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CSV = ROOT / "data" / "reference" / "gzmetro_line2_guide_2025_01_raw.csv"
SOURCE_CODE = OfficialReferenceCsvCollector.source_code


def main() -> int:
    parser = argparse.ArgumentParser(description="生成厕所设施人工审核片段")
    parser.add_argument("--input", type=Path, default=DEFAULT_CSV)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", action="store_true")
    mode.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    collector = OfficialReferenceCsvCollector(args.input)
    rows = collector.collect()
    total_fragments = 0
    preview = []
    for row in rows:
        fragments = build_fragment_rows(row)
        total_fragments += len(fragments)
        if len(preview) < 5:
            preview.append({
                "station_name": row["station_name"],
                "fragment_count": len(fragments),
                "fragments": fragments[:4],
            })

    output = {
        "mode": "DRY_RUN" if args.dry_run else "APPLY",
        "source_code": SOURCE_CODE,
        "stations_scanned": len(rows),
        "fragments_generated_from_csv": total_fragments,
        "facility_type_inference": False,
        "coordinates_generated": False,
        "preview": preview,
    }

    if args.dry_run:
        output["message"] = "未连接数据库、未执行网络请求、未创建正式设施。"
    else:
        from crawler.storage.mysql_review_repository import MySqlReviewRepository
        output["database_result"] = MySqlReviewRepository().materialize_fragments(SOURCE_CODE)
    print(json.dumps(output, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
