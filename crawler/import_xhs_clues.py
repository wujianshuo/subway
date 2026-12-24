"""小红书人工摘录线索导入。

边界（见 docs/22）：小红书不作为自动采集源。本命令只接受人工摘录的 CSV，
导入到 crawl_raw_record 原始区，不创建设施草稿、不生成坐标、不推断类别。
已存在的 clue_id 跳过，保证幂等。
"""
from __future__ import annotations

import argparse
import csv
import os
import sys
import time
from pathlib import Path

STATION_CODES = {f"GZ2-{n:03d}" for n in range(1, 25)}
CLAIM_TYPES = {
    "CLAIM_TOILET_MISSING", "CLAIM_LOCATION_WRONG", "CLAIM_CLOSED",
    "CLAIM_ROUTE_WRONG", "CLAIM_ACCESSIBLE_INFO", "CLAIM_MOTHER_BABY_INFO", "OTHER",
}
PRIORITIES = {"HIGH", "MEDIUM", "LOW"}
SOURCE_CODE = "XIAOHONGSHU_MANUAL"
MAX_SNIPPET = 200
MAX_SUMMARY = 80
MAX_PER_RUN = 50
DEFAULT_CSV = Path("data/manual_clues/xiaohongshu_clues.csv")
REQUIRED = ["clue_id", "found_date", "station_guess", "claim_type", "summary",
            "author_handle", "note_url", "collector", "verify_priority"]


class Clue:
    def __init__(self, line_no, data, errors=None, warnings=None):
        self.line_no = line_no
        self.data = data
        self.errors = errors or []
        self.warnings = warnings or []

    @property
    def ok(self):
        return not self.errors


def _env(name, default):
    return os.environ.get(name, default)


def _db_config():
    return {
        "host": _env("MYSQL_HOST", "127.0.0.1"),
        "port": int(_env("MYSQL_PORT", "3307")),
        "user": _env("MYSQL_USER", "metro2_app"),
        "password": _env("MYSQL_PASSWORD", ""),
        "database": _env("MYSQL_DATABASE", "metro2_toilet"),
    }


def read_clues(csv_path: Path):
    if not csv_path.exists():
        raise FileNotFoundError(f"找不到摘录文件：{csv_path}")
    with csv_path.open("r", encoding="utf-8-sig", newline="") as handle:
        reader = csv.DictReader(handle)
        missing = [c for c in REQUIRED if c not in (reader.fieldnames or [])]
        if missing:
            raise ValueError("缺少必填列：" + "、".join(missing))
        rows = []
        for index, raw in enumerate(reader, start=2):
            data = {k: (v or "").strip() for k, v in raw.items() if k}
            if not any(data.get(c) for c in REQUIRED):
                continue
            rows.append(Clue(index, data))
    return rows


def validate_row(clue: Clue) -> Clue:
    d = clue.data
    if not d.get("clue_id"):
        clue.errors.append("clue_id 必填")
    if not d.get("found_date"):
        clue.errors.append("found_date 必填")
    if not d.get("station_guess"):
        clue.errors.append("station_guess 必填（不确定请写：不确定）")
    code = d.get("station_code", "")
    if code and code not in STATION_CODES:
        clue.errors.append(f"station_code {code} 不在 2 号线 24 站编号内（可留空）")
    claim = d.get("claim_type", "").upper()
    if claim not in CLAIM_TYPES:
        clue.errors.append("claim_type 只能是 " + "、".join(sorted(CLAIM_TYPES)))
    else:
        d["claim_type"] = claim
    summary = d.get("summary", "")
    if not (5 <= len(summary) <= MAX_SUMMARY):
        clue.errors.append(f"summary 必须在 5 到 {MAX_SUMMARY} 字之间，当前 {len(summary)} 字")
    snippet = d.get("original_snippet", "")
    if len(snippet) > MAX_SNIPPET:
        clue.errors.append(f"original_snippet 不得超过 {MAX_SNIPPET} 字符（当前 {len(snippet)}），禁止整段转载")
    if not d.get("author_handle"):
        clue.errors.append("author_handle 必填（仅昵称）")
    url = d.get("note_url", "")
    if not url.startswith("https://www.xiaohongshu.com/"):
        clue.errors.append("note_url 必须是小红书笔记链接")
    if not d.get("collector"):
        clue.errors.append("collector 必填")
    prio = d.get("verify_priority", "").upper()
    if prio not in PRIORITIES:
        clue.errors.append("verify_priority 只能是 " + "、".join(sorted(PRIORITIES)))
    else:
        d["verify_priority"] = prio
    return clue


def validate_rows(rows):
    seen = {}
    for clue in rows:
        validate_row(clue)
        cid = clue.data.get("clue_id")
        if cid in seen:
            clue.errors.append(f"clue_id {cid} 与第 {seen[cid]} 行重复")
        else:
            seen[cid] = clue.line_no
    errors = sum(len(c.errors) for c in rows)
    warnings = sum(len(c.warnings) for c in rows)
    return rows, errors, warnings


def payload_json(clue: Clue) -> str:
    import json
    return json.dumps({
        "source_channel": "XIAOHONGSHU_MANUAL",
        "clue_id": clue.data.get("clue_id"),
        "found_date": clue.data.get("found_date"),
        "station_guess": clue.data.get("station_guess"),
        "station_code": clue.data.get("station_code") or None,
        "claim_type": clue.data.get("claim_type"),
        "summary": clue.data.get("summary"),
        "original_snippet": clue.data.get("original_snippet") or None,
        "author_handle": clue.data.get("author_handle"),
        "note_url": clue.data.get("note_url"),
        "published_date": clue.data.get("published_date") or None,
        "collector": clue.data.get("collector"),
        "verify_priority": clue.data.get("verify_priority"),
        "notes": clue.data.get("notes") or None,
        "compliance": {
            "auto_collect": False,
            "login_bypass": False,
            "snippet_max_chars": MAX_SNIPPET,
            "note": "人工摘录线索；原文版权归原作者与平台所有",
        },
    }, ensure_ascii=False)


def preview(rows) -> int:
    valid = [r for r in rows if r.ok]
    print(f"摘录线索 {len(rows)} 条；校验通过 {len(valid)} 条，退回 {len(rows) - len(valid)} 条")
    for clue in rows:
        if not clue.ok:
            print(f"  - 第{clue.line_no}行 {clue.data.get('clue_id')}：{'；'.join(clue.errors)}")
    print("导入目标：crawl_raw_record 原始区。不会创建设施草稿、不会生成坐标。")
    return 0 if not rows or len(valid) == len(rows) else 1


def apply_rows(rows) -> int:
    import mysql.connector

    valid = [r for r in rows if r.ok][:MAX_PER_RUN]
    skipped_count = max(0, len([r for r in rows if r.ok]) - MAX_PER_RUN)
    if not valid:
        print("没有通过校验的记录，未写入数据库。")
        return 1
    cfg = _db_config()
    if not cfg["password"]:
        print("缺少 MYSQL_PASSWORD")
        return 2
    conn = mysql.connector.connect(**cfg)
    cur = conn.cursor(dictionary=True)
    inserted = skipped = 0
    try:
        cur.execute("SELECT id FROM data_source WHERE source_code = %s", (SOURCE_CODE,))
        src = cur.fetchone()
        if not src:
            raise RuntimeError("数据来源 XIAOHONGSHU_MANUAL 不存在，请先执行迁移 V12")
        source_id = src["id"]
        cur.execute(
            "INSERT INTO crawl_task_log (task_code, trigger_type, started_at, task_status) "
            "VALUES (%s, 'MANUAL', NOW(), 'RUNNING')",
            ("xhs_clues_" + time.strftime("%Y%m%d%H%M%S"),))
        task_id = cur.lastrowid
        for clue in valid:
            cid = clue.data["clue_id"]
            cur.execute(
                "SELECT rr.id FROM crawl_raw_record rr WHERE rr.source_id = %s "
                "AND JSON_UNQUOTE(JSON_EXTRACT(rr.raw_payload, '$.clue_id')) = %s",
                (source_id, cid))
            if cur.fetchone():
                skipped += 1
                print(f"  - 跳过 {cid}：已导入过（幂等）")
                continue
            cur.execute(
                "INSERT INTO crawl_raw_record (task_id, source_id, external_record_id, raw_payload, "
                "payload_hash, processing_status) VALUES (%s,%s,%s,%s,%s,'PENDING')",
                (task_id, source_id, cid, payload_json(clue), _sha256(cid)))
            inserted += 1
        cur.execute("UPDATE crawl_task_log SET finished_at=NOW(), task_status='SUCCESS', "
                    "fetched_count=%s, inserted_count=%s, conflict_count=%s WHERE id=%s",
                    (len(rows), inserted, skipped, task_id))
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        cur.close()
        conn.close()
    note = f"，另有 {skipped_count} 条超出单次上限未导入" if skipped_count else ""
    print(f"入库完成：新插入 {inserted} 条，跳过 {skipped} 条（幂等）{note}。"
          f"数据在 crawl_raw_record 原始区，需后台人工审核后才可能进入设施草稿。")
    return 0


def _sha256(value: str) -> str:
    import hashlib
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="小红书人工摘录线索导入（不联网，不抓取）")
    ap.add_argument("--csv", type=Path, default=DEFAULT_CSV)
    ap.add_argument("--dry-run", dest="mode", action="store_const", const="dry", default="dry")
    ap.add_argument("--apply", dest="mode", action="store_const", const="apply")
    args = ap.parse_args()
    rows, errors, _ = validate_rows(read_clues(args.csv))
    print(f"读取 {args.csv}，共 {len(rows)} 条线索，{errors} 个校验错误")
    if args.mode == "apply":
        return apply_rows(rows)
    return preview(rows)


if __name__ == "__main__":
    sys.exit(main())
