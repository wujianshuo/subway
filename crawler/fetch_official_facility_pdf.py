"""定期下载广州地铁公开设施 PDF，并保存原文快照与文本提取结果。

该脚本只访问公开 PDF URL，不登录、不绕过验证码或访问控制。
默认不联网；必须传入 --fetch。每 30 天最多主动请求一次，除非 --force。
PDF 下载和文本提取不等于自动确认厕所类型；图例/表格分类仍需人工复核。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, Optional

import fitz
import requests

ROOT = Path(__file__).resolve().parents[1]
SOURCE_URL = "https://www.gz.gov.cn/attachment/7/7792/7792257/10198995.pdf"
SOURCE_CODE = "GZMTR_FACILITY_GUIDE_2025_01"
SNAPSHOT_DIR = ROOT / "data" / "source_snapshots"
PDF_PATH = SNAPSHOT_DIR / "guangzhou_metro_facilities_latest.pdf"
META_PATH = SNAPSHOT_DIR / "guangzhou_metro_facilities_latest.meta.json"
TEXT_PATH = SNAPSHOT_DIR / "guangzhou_metro_facilities_distribution_pages.txt"
USER_AGENT = "Metro2ToiletFinder/0.4 (educational project; respectful public-document fetcher)"
MIN_FETCH_INTERVAL_SECONDS = 30 * 24 * 60 * 60
MAX_PDF_BYTES = 25 * 1024 * 1024


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def load_meta() -> Dict[str, object]:
    if not META_PATH.exists():
        return {}
    try:
        return json.loads(META_PATH.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def extract_distribution_pages(pdf_path: Path, output_path: Path) -> Dict[str, object]:
    """提取PDF第3、4页（0-based页索引2、3）的文本；不依据文字自动判别彩色图例。"""
    document = fitz.open(str(pdf_path))
    try:
        if document.page_count < 4:
            raise ValueError("PDF页数少于4页，无法按已核对的页索引提取设施分布页")
        chunks = []
        page_stats = []
        for page_index in (2, 3):
            page = document.load_page(page_index)
            text = page.get_text("text", sort=True)
            if not text.strip():
                raise ValueError("第{}页没有提取到文本，需人工检查PDF是否改版或转为扫描件".format(page_index + 1))
            chunks.append("===== PDF第{}页（0-based索引{}） =====\n{}".format(page_index + 1, page_index, text))
            page_stats.append({"pdf_page_number": page_index + 1, "pdf_page_index": page_index, "text_chars": len(text)})
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text("\n\n".join(chunks), encoding="utf-8")
        return {"pages": page_stats, "extracted_text_path": str(output_path.relative_to(ROOT))}
    finally:
        document.close()


def fetch_pdf(force: bool = False) -> Dict[str, object]:
    SNAPSHOT_DIR.mkdir(parents=True, exist_ok=True)
    meta = load_meta()
    last_fetched = meta.get("checked_at")
    if last_fetched and not force:
        try:
            checked = datetime.fromisoformat(str(last_fetched).replace("Z", "+00:00"))
            age = (datetime.now(timezone.utc) - checked).total_seconds()
            if age < MIN_FETCH_INTERVAL_SECONDS:
                return {"status": "SKIPPED_INTERVAL", "message": "距离上次检查不足30天；如确需检查可加 --force。", "last_checked": last_fetched}
        except ValueError:
            pass

    headers = {"User-Agent": USER_AGENT, "Accept": "application/pdf,*/*;q=0.8"}
    if meta.get("etag"):
        headers["If-None-Match"] = str(meta["etag"])
    if meta.get("last_modified"):
        headers["If-Modified-Since"] = str(meta["last_modified"])

    response = requests.get(SOURCE_URL, headers=headers, timeout=(10, 60), stream=True)
    checked_at = datetime.now(timezone.utc).isoformat()
    if response.status_code == 304:
        meta["checked_at"] = checked_at
        META_PATH.write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        return {"status": "NOT_MODIFIED", "checked_at": checked_at, "sha256": meta.get("sha256")}
    response.raise_for_status()

    temp_path = PDF_PATH.with_suffix(".pdf.part")
    total = 0
    with temp_path.open("wb") as target:
        for chunk in response.iter_content(chunk_size=1024 * 128):
            if not chunk:
                continue
            total += len(chunk)
            if total > MAX_PDF_BYTES:
                temp_path.unlink(missing_ok=True)
                raise ValueError("PDF超过25MB安全上限，停止下载并人工检查")
            target.write(chunk)
    if temp_path.read_bytes()[:4] != b"%PDF":
        temp_path.unlink(missing_ok=True)
        raise ValueError("响应内容不是PDF，未覆盖上一次有效快照")
    temp_path.replace(PDF_PATH)
    digest = sha256_file(PDF_PATH)
    extraction = extract_distribution_pages(PDF_PATH, TEXT_PATH)
    new_meta = {
        "source_code": SOURCE_CODE,
        "source_url": SOURCE_URL,
        "document_issue_date": "2025-01",
        "checked_at": checked_at,
        "etag": response.headers.get("ETag"),
        "last_modified": response.headers.get("Last-Modified"),
        "content_length": total,
        "sha256": digest,
        "attribution": "广州地铁公开资料；原始文件及再利用条款需按实际使用范围核验",
        "extraction": extraction,
    }
    META_PATH.write_text(json.dumps(new_meta, ensure_ascii=False, indent=2), encoding="utf-8")
    return {"status": "DOWNLOADED", "sha256": digest, "bytes": total, **extraction}


def main() -> int:
    parser = argparse.ArgumentParser(description="下载并提取广州地铁公开设施 PDF")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", action="store_true", help="只预览来源和页码，不联网")
    mode.add_argument("--fetch", action="store_true", help="发起一次官方PDF下载/更新检查")
    parser.add_argument("--force", action="store_true", help="忽略30天请求间隔；谨慎使用")
    args = parser.parse_args()
    if args.dry_run:
        print(json.dumps({"source_code": SOURCE_CODE, "source_url": SOURCE_URL,
                          "target_pdf_pages": [3, 4], "network_request": False,
                          "message": "文本提取不会自动判定彩色图例类别；分类需人工核对。"}, ensure_ascii=False, indent=2))
        return 0
    result = fetch_pdf(force=args.force)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except requests.RequestException as exc:
        print("网络请求失败：{}".format(exc), file=sys.stderr)
        raise SystemExit(2)
