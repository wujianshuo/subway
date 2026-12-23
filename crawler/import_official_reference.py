"""将2025年广州地铁公开PDF的人工转录候选记录导入 crawl_raw_record。

示例：
  python import_official_reference.py --dry-run
  python import_official_reference.py --apply

--apply 需要 MySQL 已启动且环境变量配置正确。该脚本只写原始候选记录，
不会创建正式厕所设施、坐标或导航目标。
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from crawler.sources.official_reference_csv import OfficialReferenceCsvCollector

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CSV = ROOT / "data" / "reference" / "gzmetro_line2_guide_2025_01_raw.csv"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=DEFAULT_CSV)
    parser.add_argument("--dry-run", action="store_true", help="仅校验和预览，不写数据库")
    parser.add_argument("--apply", action="store_true", help="确认后写入 MySQL 原始数据区")
    args = parser.parse_args()

    if args.dry_run == args.apply:
        parser.error("必须且只能指定 --dry-run 或 --apply")

    collector = OfficialReferenceCsvCollector(args.input)
    records = collector.collect()
    codes = {record["station_code"] for record in records}
    duplicates = len(records) - len(codes)
    print(f"来源：{collector.source_code}")
    print(f"候选记录数：{len(records)}")
    print(f"重复站点编号数：{duplicates}")
    print("记录状态：全部 NEEDS_VISUAL_REVIEW")
    print("正式厕所设施写入数：0（设计如此）")
    print("坐标写入数：0（来源PDF不提供可直接用于地图导航的厕所坐标）")
    print("示例：")
    print(json.dumps(records[0], ensure_ascii=False, indent=2))

    if args.dry_run:
        print("DRY-RUN 完成：未连接数据库、未执行网络请求。")
        return 0

    from crawler.storage.mysql_repository import MySqlRawRepository

    result = MySqlRawRepository().import_raw_records(
        source_code=collector.source_code,
        source_name="广州地铁《卫生间、母婴室和AED信息》（2025年1月）",
        source_url="https://www.gz.gov.cn/attachment/7/7792/7792257/10198995.pdf",
        source_type="OFFICIAL_PUBLIC_PDF_REFERENCE",
        permission_status="PENDING_REVIEW",
        reuse_license="待核实公开资料自动化采集及再利用条款；本次为人工转录参考导入",
        notes="仅原始候选记录。需要对照PDF图例人工确认类别及逐条核实当前状态；禁止自动写入正式设施表。",
        records=records,
        attribution_requirement="注明广州地铁公开资料来源及发布日期；再利用授权待核实",
        storage_allowed="PENDING_REVIEW",
        display_allowed="PENDING_REVIEW",
        redistribution_allowed="PENDING_REVIEW",
    )
    print(f"数据库导入结果：{result}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
