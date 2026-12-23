"""多来源厕所数据采集与导入命令入口。默认只做本地校验，不访问网络。"""
from __future__ import annotations

import argparse
from pathlib import Path
import yaml

from crawler.import_official_reference import DEFAULT_CSV
from crawler.sources.official_reference_csv import OfficialReferenceCsvCollector

CONFIG_PATH = Path(__file__).parent / "config" / "sources.example.yaml"


def load_sources() -> list[dict]:
    if not CONFIG_PATH.exists():
        return []
    with CONFIG_PATH.open("r", encoding="utf-8") as file:
        data = yaml.safe_load(file) or {}
    return data.get("sources", [])


def validate_sources() -> int:
    sources = load_sources()
    print(f"已登记来源：{len(sources)}")
    for source in sources:
        enabled = source.get("enabled") is True
        status = source.get("permission_status", "UNKNOWN")
        ready = enabled and status == "APPROVED"
        print(f"- {source.get('code')}: enabled={enabled}, permission={status}, ready={ready}")
    print("注意：当前没有来源被标记为 APPROVED + enabled；不会自动采集。")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="广州地铁2号线厕所数据采集模块")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("validate-sources", help="检查来源登记配置，不联网")

    reference = sub.add_parser("reference-preview", help="预览2025年官方PDF的人工转录候选记录，不联网")
    reference.add_argument("--input", type=Path, default=DEFAULT_CSV)

    osm = sub.add_parser("osm-query-preview", help="构造OSM Overpass查询，不联网")
    osm.add_argument("--south", type=float, required=True)
    osm.add_argument("--west", type=float, required=True)
    osm.add_argument("--north", type=float, required=True)
    osm.add_argument("--east", type=float, required=True)

    args = parser.parse_args()
    if args.command == "validate-sources":
        return validate_sources()
    if args.command == "reference-preview":
        rows = OfficialReferenceCsvCollector(args.input).collect()
        print(f"候选站点原始记录：{len(rows)}")
        print("类别识别：未执行；坐标：无；正式设施入库：无")
        for row in rows:
            print(f"{row['station_code']} {row['station_name']}: {row['raw_table_text'][:100]}")
        return 0
    if args.command == "osm-query-preview":
        from crawler.sources.osm_overpass import OsmOverpassCollector
        collector = OsmOverpassCollector((args.south, args.west, args.north, args.east))
        print(collector.build_query())
        print("以上仅为查询预览；不会发起网络请求。")
        return 0
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
