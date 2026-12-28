"""数据质量检查命令行。

默认离线读取 CSV；加 --database 时从 MySQL 读取正式设施和导航目标做联合检查。
只输出问题清单，不自动改数据。
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from pathlib import Path

from crawler.quality.checks import check_records


def read_csv_rows(path: Path) -> list:
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        return [dict(row) for row in csv.DictReader(handle)]


def read_database() -> list:
    from crawler.storage.mysql_review_repository import MysqlReviewRepository  # noqa: F401  复用连接配置

    import mysql.connector

    config = {
        "host": _env("MYSQL_HOST", "127.0.0.1"),
        "port": int(_env("MYSQL_PORT", "3307")),
        "user": _env("MYSQL_USER", "metro2_app"),
        "password": _env("MYSQL_PASSWORD", ""),
        "database": _env("MYSQL_DATABASE", "metro2_toilet"),
    }
    connection = mysql.connector.connect(**config)
    try:
        cursor = connection.cursor(dictionary=True)
        cursor.execute(
            "SELECT f.id, f.facility_code, f.facility_name, f.facility_type, f.station_id, f.floor_desc, "
            "f.paid_area_status, f.has_mother_baby, f.has_accessible_facility, f.operating_status, "
            "f.in_station, f.verification_status, f.last_verified_at, f.source_id, "
            "nt.longitude, nt.latitude, nt.coordinate_system "
            "FROM metro_facility f LEFT JOIN facility_navigation_target nt ON nt.facility_id = f.id "
            "WHERE f.status IN ('ACTIVE','DRAFT')")
        rows = cursor.fetchall()
        cursor.close()
        return rows
    finally:
        connection.close()


def _env(name: str, default: str) -> str:
    import os

    return os.environ.get(name, default)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="广州地铁2号线厕所数据质量检查")
    parser.add_argument("--csv", type=Path, help="离线检查用的CSV文件")
    parser.add_argument("--database", action="store_true", help="连接MySQL检查正式数据")
    parser.add_argument("--json", type=Path, help="把结果写入JSON文件")
    parser.add_argument("--strict", action="store_true", help="有警告也返回非零退出码")
    args = parser.parse_args(argv)

    if args.csv:
        rows = read_csv_rows(args.csv)
    elif args.database:
        rows = read_database()
    else:
        parser.error("请指定 --csv 文件或 --database 参数")
        return 2

    report = check_records(rows)
    print(f"检查记录：{report.checked} 条；错误 {len(report.errors)} 项，提醒 {len(report.warnings)} 项")
    for issue in report.issues:
        print(f"[{issue.severity}] {issue.check} · {issue.record} · {issue.message}")
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(report.as_dict(), ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"结果已写入 {args.json}")
    if report.errors:
        return 1
    return 1 if (args.strict and report.warnings) else 0


if __name__ == "__main__":
    sys.exit(main())
