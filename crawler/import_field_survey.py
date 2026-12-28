"""实地调查表入库。

默认只校验和预览，不写数据库。正式入库时把记录写成 DRAFT 设施草稿、导航目标和
路线草稿，仍然需要在管理后台由发布审核员确认后才对乘客端可见。
已存在的 facility_code 一律跳过，不覆盖现场已发布的数据。
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from datetime import datetime
from pathlib import Path

from crawler.field_survey import load_and_validate, summarise

SOURCE_CODE = "FIELD_SURVEY_OWN"
DEFAULT_CSV = Path("data/import_template/field_survey_template.csv")


def _env(name: str, default: str = "") -> str:
    return os.environ.get(name, default).strip()


def db_config() -> dict:
    return {
        "host": _env("MYSQL_HOST", "127.0.0.1"),
        "port": int(_env("MYSQL_PORT", "3307") or 3307),
        "user": _env("MYSQL_USER", "metro2_app"),
        "password": _env("MYSQL_PASSWORD"),
        "database": _env("MYSQL_DATABASE", "metro2_toilet"),
    }


def _nullable_tri(value):
    return {"YES": 1, "NO": 0}.get((value or "").upper(), None)


def preview(rows) -> int:
    summary = summarise(rows)
    print(f"实地调查记录：{summary['total']} 条；校验通过 {summary['valid']} 条，退回 {summary['rejected']} 条")
    print(f"含坐标 {summary['with_coordinates']} 条，含路线 {summary['with_routes']} 条，"
          f"未核实字段 {summary['unverified_fields']} 处（入库后保持为空，显示为未核实）")
    for row in rows:
        if not row.ok:
            print(f"- 第{row.line_no}行 {row.data.get('survey_code')} 退回原因：{'；'.join(row.errors)}")
        for note in row.warnings:
            print(f"  提醒 第{row.line_no}行 {row.data.get('survey_code')}：{note}")
    return 0 if summary["rejected"] == 0 else 1


def apply_rows(rows) -> int:
    import mysql.connector

    valid = [row for row in rows if row.ok]
    if not valid:
        print("没有通过校验的记录，未写入数据库。")
        return 1

    config = db_config()
    if not config["password"]:
        print("缺少 MYSQL_PASSWORD，无法写入。")
        return 2
    connection = mysql.connector.connect(**config)
    cursor = connection.cursor(dictionary=True)
    created = skipped = 0
    try:
        cursor.execute("SELECT id FROM data_source WHERE source_code = %s", (SOURCE_CODE,))
        source = cursor.fetchone()
        if not source:
            raise RuntimeError(
                "数据来源 FIELD_SURVEY_OWN 不存在。请先执行数据库迁移 V7，或先在后台登记实地调查来源。")
        source_id = source["id"]
        cursor.execute(
            "INSERT INTO crawl_task_log (task_code, trigger_type, started_at, task_status) VALUES (%s, 'MANUAL', NOW(), 'RUNNING')",
            ("field_survey_" + datetime.now().strftime("%Y%m%d%H%M%S"),))
        task_id = cursor.lastrowid

        for row in valid:
            data = row.data
            facility_code = row.facility_code
            cursor.execute("SELECT id, status FROM metro_facility WHERE facility_code = %s", (facility_code,))
            existing = cursor.fetchone()
            if existing:
                skipped += 1
                print(f"- 跳过 {facility_code}：库中已存在（status={existing['status']}），"
                      f"如需修改请在管理后台提交变更申请")
                continue

            cursor.execute("SELECT id, station_name FROM metro_station WHERE station_code = %s",
                           (data["station_code"],))
            station = cursor.fetchone()
            if not station:
                print(f"- 跳过 {facility_code}：站点编号 {data['station_code']} 不在库中")
                skipped += 1
                continue

            cursor.execute(
                "INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                "toilet_gender, in_station, paid_area_status, floor_desc, exit_no, location_desc, "
                "has_mother_baby, has_accessible_facility, male_facility_desc, female_facility_desc, "
                "mother_baby_location_desc, accessible_location_desc, operating_status, open_time_desc, "
                "verification_status, source_id, status, verification_note, verified_by) "
                "VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,'PENDING',%s,'DRAFT',%s,%s)",
                (facility_code, station["id"], data["facility_name"], data["facility_type"].upper(),
                 data.get("toilet_gender") or None, _nullable_tri(data.get("in_station")),
                 (data.get("paid_area_status") or "UNKNOWN").upper() or "UNKNOWN",
                 data.get("floor_desc") or None, data.get("exit_no") or None, data["location_desc"],
                 _nullable_tri(data.get("has_mother_baby")), _nullable_tri(data.get("has_accessible_facility")),
                 data.get("male_facility_desc") or None, data.get("female_facility_desc") or None,
                 data.get("mother_baby_location") or None, data.get("accessible_location") or None,
                 (data.get("operating_status") or "UNKNOWN").upper(), data.get("open_time_desc") or None,
                 source_id, f"实地核实：{data['verified_date']}，核实人：{data['verifier']}", data["verifier"]))
            facility_id = cursor.lastrowid
            created += 1

            if data.get("longitude") and data.get("coordinate_system", "").upper() == "GCJ02":
                cursor.execute(
                    "INSERT INTO facility_navigation_target (facility_id, target_type, target_name, longitude, "
                    "latitude, coordinate_system, precision_level, verified, verification_note) "
                    "VALUES (%s,%s,%s,%s,%s,'GCJ02',%s,1,%s)",
                    (facility_id, (data.get("nav_target_type") or "FACILITY").upper(),
                     data.get("nav_target_name") or data["facility_name"],
                     float(data["longitude"]), float(data["latitude"]),
                     "FACILITY_POINT" if data.get("nav_target_type", "").upper() in ("", "FACILITY") else "ACCESS_POINT",
                     f"现场采集，坐标来源：{data.get('coord_source')}，核实人：{data['verifier']}"))

            steps = []
            if data.get("route_steps"):
                try:
                    steps = json.loads(data["route_steps"])
                except json.JSONDecodeError:
                    steps = []
            if steps:
                cursor.execute(
                    "INSERT INTO facility_route (facility_id, route_name, route_type, start_point_desc, "
                    "end_point_desc, route_status, created_by, updated_by) "
                    "VALUES (%s,%s,%s,%s,%s,'DRAFT',%s,%s)",
                    (facility_id, data.get("route_name") or "站内路线",
                     "IN_STATION" if data.get("in_station", "").upper() != "NO" else "TO_STATION",
                     steps[0].get("instruction", "起点"), data.get("nav_target_name") or data["facility_name"],
                     data["verifier"], data["verifier"]))
                route_id = cursor.lastrowid
                for index, step in enumerate(steps, start=1):
                    cursor.execute(
                        "INSERT INTO facility_route_step (route_id, step_order, instruction, direction, landmark, "
                        "floor_desc, distance_desc, step_note) VALUES (%s,%s,%s,%s,%s,%s,%s,%s)",
                        (route_id, index, step.get("instruction"), step.get("direction"),
                         step.get("landmark"), step.get("floor"), step.get("distance"),
                         f"待补照片：{data['photo_files']}" if data.get("photo_files") else None))

        cursor.execute(
            "UPDATE crawl_task_log SET finished_at=NOW(), task_status='SUCCESS', fetched_count=%s, "
            "inserted_count=%s, conflict_count=%s, failed_count=%s WHERE id=%s",
            (len(rows), created, skipped, len(rows) - len(valid), task_id))
        connection.commit()
    except Exception:
        connection.rollback()
        raise
    finally:
        cursor.close()
        connection.close()
    print(f"入库完成：新建设施草稿 {created} 条，跳过 {skipped} 条。草稿仍需后台发布审核后才对乘客可见。")
    return 0


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="实地调查表校验与入库")
    parser.add_argument("--csv", type=Path, default=DEFAULT_CSV)
    parser.add_argument("--dry-run", dest="mode", action="store_const", const="dry", default="dry")
    parser.add_argument("--apply", dest="mode", action="store_const", const="apply")
    args = parser.parse_args(argv)

    rows, errors, _warnings = load_and_validate(args.csv)
    print(f"读取 {args.csv}，发现 {len(rows)} 条记录，{errors} 个校验错误")
    if args.mode == "apply":
        return apply_rows(rows)
    return preview(rows)


if __name__ == "__main__":
    sys.exit(main())
