"""导入官方PDF的历史设施候选转录记录；只写候选表，不创建正式设施和坐标。"""
from __future__ import annotations

import argparse
import csv
import os
from pathlib import Path
from typing import Dict, List

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CSV = ROOT / "data" / "reference" / "guangzhou_metro_line2_facility_candidates_2025_01.csv"
SOURCE_URL = "https://www.gz.gov.cn/attachment/7/7792/7792257/10198995.pdf"
SOURCE_CODE = "GZMTR_FACILITY_GUIDE_2025_01"
REQUIRED = {"candidate_code", "station_code", "station_name", "candidate_type", "candidate_name", "location_desc", "source_document_date", "source_pdf_page_index", "source_legend", "source_note"}


def read_candidates(path: Path) -> List[Dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        missing = REQUIRED - set(reader.fieldnames or [])
        if missing:
            raise ValueError("CSV缺少字段：{}".format(", ".join(sorted(missing))))
        rows = []
        seen = set()
        for row in reader:
            if not row.get("candidate_code") or row["candidate_code"] in seen:
                raise ValueError("candidate_code为空或重复：{}".format(row.get("candidate_code")))
            seen.add(row["candidate_code"])
            if not row.get("location_desc", "").strip():
                raise ValueError("位置描述不能为空：{}".format(row["candidate_code"]))
            if row.get("candidate_type") not in {"STATION_TOILET", "OUTSIDE_PUBLIC_TOILET", "OUTSIDE_COMMERCIAL_TOILET", "MOTHER_BABY_ROOM", "UNCLASSIFIED_MIXED"}:
                raise ValueError("未知候选类型：{}".format(row.get("candidate_type")))
            rows.append(row)
    return rows


def import_rows(rows: List[Dict[str, str]]) -> Dict[str, int]:
    try:
        import mysql.connector
    except ImportError as exc:
        raise RuntimeError("缺少mysql-connector-python，请先安装crawler/requirements.txt") from exc
    connection = mysql.connector.connect(
        host=os.getenv("MYSQL_HOST", "127.0.0.1"),
        port=int(os.getenv("MYSQL_PORT", "3307")),
        user=os.getenv("MYSQL_USER", "metro2_app"),
        password=os.getenv("MYSQL_PASSWORD", "change_me_app_password"),
        database=os.getenv("MYSQL_DATABASE", "metro2_toilet"), charset="utf8mb4")
    inserted = updated = unmatched = 0
    try:
        cursor = connection.cursor(dictionary=True)
        cursor.execute(
            """INSERT INTO data_source (source_code, source_name, source_type, source_url, access_method,
               permission_status, reuse_license, enabled, notes, access_frequency, storage_allowed,
               display_allowed, redistribution_allowed, attribution_requirement, last_checked_at)
               VALUES (%s,%s,'OFFICIAL_PUBLIC_PDF',%s,'OFFICIAL_PDF_REFERENCE','PENDING_REVIEW',
               '公开文件的自动化采集、存储和对外再利用范围待进一步核验',0,%s,'MONTHLY_CHECK',
               'LOCAL_RESEARCH_ONLY','LOCAL_REFERENCE_PREVIEW','NOT_FOR_REDISTRIBUTION',%s,NOW())
               ON DUPLICATE KEY UPDATE source_name=VALUES(source_name), source_url=VALUES(source_url),
               notes=VALUES(notes), last_checked_at=NOW()""",
            (SOURCE_CODE, "广州地铁《卫生间、母婴室和AED信息》（2025年1月）", SOURCE_URL,
             "历史资料候选；只供本地研究和人工核实，不代表当前设施状态；不得据此导航。",
             "署名：广州地铁公开资料；公开传播前需核验原始文件的再利用条件"))
        cursor.execute("SELECT id FROM data_source WHERE source_code=%s", (SOURCE_CODE,))
        source_id = cursor.fetchone()["id"]
        for row in rows:
            cursor.execute("SELECT id FROM metro_station WHERE station_code=%s", (row["station_code"],))
            station = cursor.fetchone()
            if not station:
                unmatched += 1
                continue
            cursor.execute(
                """INSERT INTO facility_source_candidate
                   (candidate_code, station_id, candidate_type, candidate_name, location_desc,
                    source_id, source_document_date, source_pdf_page_index, source_legend,
                    source_note, verification_status, current_status, is_navigation_eligible)
                   VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,'PENDING_FIELD_VERIFICATION','HISTORICAL_REFERENCE',0)
                   ON DUPLICATE KEY UPDATE station_id=VALUES(station_id),
                    candidate_type=IF(verification_status='PENDING_FIELD_VERIFICATION', VALUES(candidate_type), candidate_type),
                    candidate_name=IF(verification_status='PENDING_FIELD_VERIFICATION', VALUES(candidate_name), candidate_name),
                    location_desc=IF(verification_status='PENDING_FIELD_VERIFICATION', VALUES(location_desc), location_desc),
                    source_document_date=VALUES(source_document_date), source_pdf_page_index=VALUES(source_pdf_page_index),
                    source_legend=VALUES(source_legend), source_note=VALUES(source_note)""",
                (row["candidate_code"], station["id"], row["candidate_type"], row["candidate_name"],
                 row["location_desc"], source_id, row["source_document_date"], int(row["source_pdf_page_index"]),
                 row["source_legend"], row["source_note"]))
            if cursor.rowcount == 1:
                inserted += 1
            else:
                updated += 1
        connection.commit()
        return {"inserted_or_affected": inserted + updated, "inserted": inserted,
                "updated_or_unchanged": updated, "station_unmatched": unmatched}
    except Exception:
        connection.rollback()
        raise
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description="导入2025年官方PDF的历史设施候选数据")
    parser.add_argument("--input", type=Path, default=DEFAULT_CSV)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", action="store_true")
    mode.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    rows = read_candidates(args.input)
    summary = {"source_code": SOURCE_CODE, "candidate_count": len(rows),
               "station_count": len(set(row["station_code"] for row in rows)),
               "coordinate_count": 0, "created_official_facility_count": 0,
               "all_candidates_non_navigation": True}
    if args.dry_run:
        summary["preview"] = [rows[0], next(row for row in rows if row["station_code"] == "GZ2-019")]
        summary["message"] = "DRY-RUN：未连接数据库，未生成正式设施或坐标。"
    else:
        summary["database_result"] = import_rows(rows)
    import json
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
