"""将来源快照写入 MySQL 原始数据区，不直接覆盖正式厕所设施。"""
from __future__ import annotations

import hashlib
import json
import os
from datetime import datetime
from typing import Any


class MySqlRawRepository:
    def __init__(self):
        try:
            import mysql.connector  # type: ignore
        except ImportError as exc:
            raise RuntimeError("缺少 mysql-connector-python，请先 pip install -r requirements.txt") from exc
        self.connector = mysql.connector

    def connect(self):
        return self.connector.connect(
            host=os.getenv("MYSQL_HOST", "127.0.0.1"),
            port=int(os.getenv("MYSQL_PORT", "3307")),
            user=os.getenv("MYSQL_USER", "metro2_app"),
            password=os.getenv("MYSQL_PASSWORD", "change_me_app_password"),
            database=os.getenv("MYSQL_DATABASE", "metro2_toilet"),
            charset="utf8mb4",
        )

    def import_raw_records(
        self,
        source_code: str,
        source_name: str,
        source_url: str,
        source_type: str,
        permission_status: str,
        reuse_license: str | None,
        notes: str,
        records: list[dict[str, Any]],
        trigger_type: str = "MANUAL_IMPORT",
        access_method: str = "MANUAL_REFERENCE_IMPORT",
        attribution_requirement: str = "按来源文件及许可要求署名",
        storage_allowed: str = "PENDING_REVIEW",
        display_allowed: str = "PENDING_REVIEW",
        redistribution_allowed: str = "PENDING_REVIEW",
    ) -> dict[str, int]:
        connection = self.connect()
        try:
            cursor = connection.cursor(dictionary=True)
            cursor.execute(
                """INSERT INTO data_source
                   (source_code, source_name, source_type, source_url, access_method,
                    permission_status, reuse_license, enabled, notes,
                    access_frequency, storage_allowed, display_allowed,
                    redistribution_allowed, attribution_requirement, last_checked_at)
                   VALUES (%s,%s,%s,%s,%s,%s,%s,0,%s,%s,%s,%s,%s,%s,%s)
                   ON DUPLICATE KEY UPDATE source_name=VALUES(source_name),
                     source_url=VALUES(source_url), permission_status=VALUES(permission_status),
                     reuse_license=VALUES(reuse_license), notes=VALUES(notes),
                     last_checked_at=VALUES(last_checked_at)""",
                (source_code, source_name, source_type, source_url, access_method,
                 permission_status, reuse_license, notes, "MANUAL_REVIEW",
                 storage_allowed, display_allowed, redistribution_allowed,
                 attribution_requirement, datetime.now()),
            )
            cursor.execute("SELECT id FROM data_source WHERE source_code=%s", (source_code,))
            source_id = cursor.fetchone()["id"]
            started = datetime.now()
            cursor.execute(
                """INSERT INTO crawl_task_log
                   (task_code, trigger_type, started_at, task_status, fetched_count)
                   VALUES (%s,%s,%s,'RUNNING',%s)""",
                (f"IMPORT_{source_code}", trigger_type, started, len(records)),
            )
            task_id = cursor.lastrowid
            inserted = 0
            unchanged = 0
            changed = 0
            unmatched = 0
            for record in records:
                station = None
                if record.get("station_code") or record.get("station_name"):
                    cursor.execute(
                        "SELECT id FROM metro_station WHERE station_code=%s OR station_name=%s LIMIT 1",
                        (record.get("station_code"), record.get("station_name")),
                    )
                    station = cursor.fetchone()
                    match_status = "MATCHED" if station else "NEEDS_STATION_MATCH"
                else:
                    match_status = "NEEDS_SPATIAL_MATCH"
                payload = dict(record)
                payload["station_match_id"] = station["id"] if station else None
                payload["station_match_status"] = match_status
                encoded = json.dumps(payload, ensure_ascii=False, sort_keys=True)
                digest = hashlib.sha256(encoded.encode("utf-8")).hexdigest()
                base_external_id = record.get("external_record_id") or (
                    f"{source_code}:{record.get('station_code')}:2025-01"
                )
                # 以内容哈希作为版本后缀：相同内容重复导入幂等，内容变化保留新快照。
                external_id = f"{base_external_id}:{digest[:12]}"[:200]
                cursor.execute(
                    "SELECT id, payload_hash FROM crawl_raw_record WHERE source_id=%s AND external_record_id=%s",
                    (source_id, external_id),
                )
                existing = cursor.fetchone()
                if existing is None:
                    cursor.execute(
                        """INSERT INTO crawl_raw_record
                           (task_id, source_id, external_record_id, raw_payload, payload_hash, processing_status)
                           VALUES (%s,%s,%s,%s,%s,%s)""",
                        (task_id, source_id, external_id, encoded, digest,
                         "PENDING_REVIEW" if station else match_status),
                    )
                    inserted += 1
                elif existing["payload_hash"] == digest:
                    unchanged += 1
                else:
                    cursor.execute(
                        """UPDATE crawl_raw_record SET task_id=%s, raw_payload=%s,
                           payload_hash=%s, processing_status=%s WHERE id=%s""",
                        (task_id, encoded, digest,
                         "PENDING_REVIEW" if station else match_status, existing["id"]),
                    )
                    changed += 1
                unmatched += 0 if station else 1
            cursor.execute(
                """UPDATE crawl_task_log SET finished_at=%s, task_status='SUCCESS',
                   inserted_count=%s, updated_count=%s, conflict_count=%s WHERE id=%s""",
                (datetime.now(), inserted, changed, unmatched, task_id),
            )
            connection.commit()
            return {
                "raw_records_inserted": inserted,
                "raw_records_updated": changed,
                "raw_records_unchanged": unchanged,
                "station_unmatched": unmatched,
            }
        except Exception:
            connection.rollback()
            raise
        finally:
            connection.close()
