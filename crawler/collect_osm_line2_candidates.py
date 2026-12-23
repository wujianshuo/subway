"""基于OSM广州地铁2号线路线关系，采集站点周边公共厕所候选。

默认dry-run不联网。网络采集需显式--fetch，并确认ODbL义务；写MySQL还需--apply。
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from crawler.sources.osm_line2_route import OsmLine2RouteCollector

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_OUTPUT = ROOT / "data" / "reference" / "osm_line2_toilet_candidates_latest.json"


def main() -> int:
    parser = argparse.ArgumentParser(description="采集广州地铁2号线周边OSM公共厕所候选")
    parser.add_argument("--fetch", action="store_true", help="发起Overpass网络请求")
    parser.add_argument("--apply", action="store_true", help="采集后写入MySQL原始数据区；必须同时使用--fetch")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--i-understand-odbl", action="store_true", help="确认已落实ODbL署名、共享和再分发义务")
    args = parser.parse_args()
    collector = OsmLine2RouteCollector()
    if not args.fetch:
        print("DRY-RUN：未联网。线路关系ID：3244073；站点半径：450米。")
        print(collector.build_station_query())
        print("所有结果只进入原始候选数据区，不直接展示或导航。")
        return 0
    if not args.i_understand_odbl:
        parser.error("采集前请确认ODbL许可义务，并添加--i-understand-odbl")
    result = collector.fetch()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("匹配到OSM站点：{}；厕所POI候选：{}。".format(len(result["station_points"]), len(result["candidates"])))
    print("候选JSON：{}".format(args.output))
    if args.apply:
        from crawler.storage.mysql_repository import MySqlRawRepository
        raw_result = MySqlRawRepository().import_raw_records(
            source_code="OSM_GZ_METRO_LINE2_TOILETS",
            source_name="OpenStreetMap广州地铁2号线周边厕所POI候选",
            source_url="https://www.openstreetmap.org/relation/3244073",
            source_type="OSM_ODBL",
            permission_status="CONDITIONAL_REVIEW",
            reuse_license="ODbL-1.0",
            notes="仅查询2号线OSM路线关系站点周边450米amenity=toilets；结果是众包POI候选，不证明是地铁站内部厕所；需人工核对和遵守ODbL。",
            records=result["candidates"],
            trigger_type="MANUAL_OSM_LINE2_FETCH",
            access_method="OVERPASS_API",
            attribution_requirement="© OpenStreetMap contributors；按ODbL-1.0履行署名及数据库共享义务",
            storage_allowed="CONDITIONAL_ODBL",
            display_allowed="CONDITIONAL_ODBL",
            redistribution_allowed="CONDITIONAL_ODBL")
        print("MySQL原始候选区导入：{}".format(raw_result))
    else:
        print("未写入数据库；如需导入请增加--apply。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
