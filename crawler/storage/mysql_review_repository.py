"""将原始快照拆分为审核片段；不写入正式设施表。"""
from __future__ import annotations

import json
import os
from typing import Any

from crawler.pipeline.fragmenter import build_fragment_rows


class MySqlReviewRepository:
    def __init__(self):
        try:
            import mysql.connector  # type: ignore
        except ImportError as exc:
            raise RuntimeError(
                "缺少 mysql-connector-python，请先 pip install -r crawler/requirements.txt"
            ) from exc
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

    def materialize_fragments(self, source_code: str) -> dict[str, int]:
        connection = self.connect()
        try:
            cursor = connection.cursor(dictionary=True)
            cursor.execute(
                """SELECT rr.id AS raw_record_id, rr.raw_payload, ds.source_code
                   FROM crawl_raw_record rr
                   JOIN data_source ds ON ds.id = rr.source_id
                   WHERE ds.source_code = %s
                   ORDER BY rr.id""",
                (source_code,),
            )
            raw_records = cursor.fetchall()
            if not raw_records:
                raise RuntimeError(
                    f"数据库中没有来源 {source_code} 的原始记录；请先运行 "
                    "python -m crawler.import_official_reference --apply"
                )
            inserted = unchanged = 0
            for raw_record in raw_records:
                payload = raw_record["raw_payload"]
                if isinstance(payload, str):
                    payload = json.loads(payload)
                rows = build_fragment_rows(payload)
                station_id = payload.get("station_match_id")
                for row in rows:
                    cursor.execute(
                        """INSERT INTO crawl_raw_fragment
                           (raw_record_id, station_id, fragment_no, raw_text,
                            proposed_facility_type, review_status)
                           VALUES (%s,%s,%s,%s,'UNCLASSIFIED','PENDING_REVIEW')
                           ON DUPLICATE KEY UPDATE
                             raw_text = VALUES(raw_text),
                             station_id = VALUES(station_id),
                             updated_at = CURRENT_TIMESTAMP""",
                        (raw_record["raw_record_id"], station_id,
                         row["fragment_no"], row["raw_text"]),
                    )
                    # mysql-connector: 1=insert, 0=no change, 2=changed duplicate update.
                    if cursor.rowcount == 1:
                        inserted += 1
                    else:
                        unchanged += 1
            connection.commit()
            return {
                "raw_records_scanned": len(raw_records),
                "fragments_inserted": inserted,
                "fragments_unchanged_or_updated": unchanged,
            }
        except Exception:
            connection.rollback()
            raise
        finally:
            connection.close()
