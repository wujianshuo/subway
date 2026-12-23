"""按用户明确提供的范围采集OSM厕所候选数据。

默认只预览查询，不联网。真正抓取必须显式添加 --fetch；写入数据库还需 --apply。
此脚本不是高德POI爬虫，不采集高德数据。
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from crawler.sources.osm_overpass import OsmOverpassCollector


def parse_bbox(value: str) -> tuple[float, float, float, float]:
    try:
        parts = tuple(float(part.strip()) for part in value.split(","))
    except ValueError as exc:
        raise argparse.ArgumentTypeError("bbox 必须是 south,west,north,east 四个数字") from exc
    if len(parts) != 4:
        raise argparse.ArgumentTypeError("bbox 必须是 south,west,north,east 四个数字")
    return parts  # type: ignore[return-value]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--bbox", required=True, type=parse_bbox, help="WGS84范围：south,west,north,east")
    parser.add_argument("--fetch", action="store_true", help="明确允许发起一次Overpass网络请求")
    parser.add_argument("--apply", action="store_true", help="将候选原始记录写入MySQL；必须同时使用--fetch")
    parser.add_argument("--output", type=Path, default=Path("data/reference/osm_candidates_latest.json"))
    parser.add_argument("--i-understand-odbl", action="store_true", help="确认已落实ODbL署名、数据分层及再分发策略")
    args = parser.parse_args()

    collector = OsmOverpassCollector(args.bbox)
    print("本次只查询 amenity=toilets；候选数据坐标为WGS84。")
    print(f"查询范围(WGS84)：{args.bbox}")
    if not args.fetch:
        print(collector.build_query())
        print("预览完成：未发起网络请求。需要显式添加 --fetch 才会请求Overpass。")
        return 0

    if not args.i_understand_odbl:
        parser.error("采集OSM数据前必须确认ODbL署名和数据库许可策略，并添加 --i-understand-odbl")

    records = collector.collect()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"采集完成：{len(records)}条OSM厕所候选记录，已保存到 {args.output}")
    print("所有记录均标记 PENDING_REVIEW，不可直接向用户展示。")

    if args.apply:
        from crawler.storage.mysql_repository import MySqlRawRepository
        result = MySqlRawRepository().import_raw_records(
            source_code="OPENSTREETMAP_OVERPASS",
            source_name="OpenStreetMap Overpass 公共厕所候选数据",
            source_url="https://www.openstreetmap.org/copyright",
            source_type="OSM_ODBL",
            permission_status="CONDITIONAL_REVIEW",
            reuse_license="ODbL-1.0",
            notes="仅候选数据区；须显示© OpenStreetMap contributors并遵守ODbL相关义务；人工空间匹配后才可进入正式设施表。",
            records=records,
            trigger_type="MANUAL_OSM_FETCH",
            access_method="OVERPASS_API",
            attribution_requirement="© OpenStreetMap contributors；按ODbL-1.0履行署名及数据库共享义务",
            storage_allowed="CONDITIONAL_ODBL",
            display_allowed="CONDITIONAL_ODBL",
            redistribution_allowed="CONDITIONAL_ODBL",
        )
        print(f"MySQL原始候选数据导入结果：{result}")
    else:
        print("未写入MySQL；如需写入，请同时添加 --apply。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
