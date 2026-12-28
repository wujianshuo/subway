"""站内路线与照片端到端联调。

用真实 HTTP 调用后台接口，验证"提交步骤""上传照片""隐私审核""发布路线"确实写进数据库，
并且照片文件真的落盘、对外输出受隐私状态控制。脚本会在开发库创建一个临时设施，
结束时自动清理，不会留下假的厕所数据。

用法（从项目根目录）：
    python scripts/verify_routes_photos.py --password 后台登录口令
    python scripts/verify_routes_photos.py --password xxx --keep

数据库连接沿用 crawler 的环境变量：MYSQL_HOST / MYSQL_PORT / MYSQL_USER / MYSQL_PASSWORD / MYSQL_DATABASE
"""
from __future__ import annotations

import argparse
import io
import os
import sys
import time
from pathlib import Path

import requests

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print(("[PASS] " if ok else "[FAIL] ") + name + ("" if ok else "  :: " + str(detail)[:220]))


def jpeg_with_exif():
    payload = b"Exif\x00\x00" + b"GPS_LAT=23.0976;GPS_LON=113.2771;MAKE=TESTPHONE;MODEL=E2E"
    length = len(payload) + 2
    out = io.BytesIO()
    out.write(bytes([0xFF, 0xD8]))
    out.write(bytes([0xFF, 0xE1, (length >> 8) & 0xFF, length & 0xFF]))
    out.write(payload)
    out.write(bytes([0xFF, 0xDA, 0x00, 0x02, 0x11, 0x22]))
    out.write(bytes([0xFF, 0xD9]))
    return out.getvalue()


class Backend:
    def __init__(self, base, username, password):
        self.base = base
        self.s = requests.Session()
        r = self.s.post(base + "/api/v1/admin/auth/login",
                        json={"username": username, "password": password}, timeout=20)
        if r.status_code != 200:
            raise SystemExit("后台登录失败：" + str(r.status_code) + " " + r.text[:200])
        self.csrf = r.json()["csrfToken"]

    def get(self, path, anon=False):
        s = requests.Session() if anon else self.s
        return s.get(self.base + path, timeout=25)

    def post(self, path, body=None, anon=False):
        s = requests.Session() if anon else self.s
        headers = {} if anon else {"X-CSRF-Token": self.csrf}
        return s.post(self.base + path, json=body if body is not None else {}, headers=headers, timeout=25)

    def put(self, path, body):
        return self.s.put(self.base + path, json=body, headers={"X-CSRF-Token": self.csrf}, timeout=25)


def db_connect():
    import mysql.connector
    return mysql.connector.connect(
        host=os.environ.get("MYSQL_HOST", "127.0.0.1"),
        port=int(os.environ.get("MYSQL_PORT", "3307")),
        user=os.environ.get("MYSQL_USER", "metro2_app"),
        password=os.environ.get("MYSQL_PASSWORD", ""),
        database=os.environ.get("MYSQL_DATABASE", "metro2_toilet"), autocommit=True)


def main():
    ap = argparse.ArgumentParser(description="站内路线与照片端到端联调")
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--username", default="admin")
    ap.add_argument("--password", default=os.environ.get("E2E_PASSWORD", ""))
    ap.add_argument("--media-root", default="data/media")
    ap.add_argument("--keep", action="store_true", help="保留本次创建的测试数据")
    args = ap.parse_args()
    if not args.password:
        print("必须提供后台登录口令：--password 或环境变量 E2E_PASSWORD")
        return 2

    station = "GZ2-009"
    code = "E2E-" + time.strftime("%H%M%S")
    media_root = Path(args.media_root).resolve()
    saved_files = []

    conn = db_connect()
    cur = conn.cursor(dictionary=True)
    cur.execute("SELECT id FROM metro_station WHERE station_code = %s", (station,))
    row = cur.fetchone()
    if not row:
        print("找不到站点 " + station + "，请确认已执行迁移 V2。")
        return 2
    station_id = row["id"]
    cur.execute("SELECT id FROM data_source WHERE display_allowed = 'ALLOWED' ORDER BY id LIMIT 1")
    src = cur.fetchone()
    if not src:
        print("库里没有 display_allowed=ALLOWED 的来源，无法创建可发布的测试设施。")
        return 2
    source_id = src["id"]

    print("=== 1 准备联调用设施（结束会自动删除） ===")
    cur.execute("INSERT INTO metro_facility (facility_code, station_id, facility_name, facility_type, "
                "in_station, paid_area_status, floor_desc, exit_no, location_desc, operating_status, "
                "verification_status, source_id, status) VALUES (%s,%s,%s,'TOILET',1,'IN','站厅层','B口',"
                "'联调临时数据，勿发布','UNKNOWN','VERIFIED',%s,'ACTIVE')",
                (code, station_id, "联调测试厕所 " + code, source_id))
    conn.commit()
    cur.execute("SELECT id FROM metro_facility WHERE facility_code = %s", (code,))
    facility_id = cur.fetchone()["id"]
    check("测试设施已建档", facility_id > 0, facility_id)

    print("=== 2 登录后台 ===")
    api = Backend(args.base, args.username, args.password)
    check("会话可用，身份接口 200", api.get("/api/v1/admin/auth/me").status_code == 200, "")

    print("=== 3 创建路线草稿 ===")
    created = api.post("/api/v1/admin/facilities/%s/routes" % facility_id,
                      {"routeName": "联调路线", "routeType": "IN_STATION",
                       "startPointDesc": "昌岗站B出入口进闸后"})
    check("创建路线返回 200", created.status_code == 200, created.text[:200])
    route_id = created.json().get("routeId") if created.status_code == 200 else None

    print("=== 4 提交步骤 ===")
    s1 = api.post("/api/v1/admin/routes/%s/steps" % route_id,
                  {"instruction": "进闸后沿通道直行30米", "direction": "STRAIGHT",
                   "landmark": "客服中心", "floorDesc": "站厅层"})
    check("第1步提交返回 200", s1.status_code == 200, s1.text[:200])
    s2 = api.post("/api/v1/admin/routes/%s/steps" % route_id,
                  {"instruction": "右转到达厕所门口", "direction": "RIGHT", "floorDesc": "站厅层"})
    check("第2步提交返回 200", s2.status_code == 200, s2.text[:200])
    cur.execute("SELECT COUNT(*) AS n FROM facility_route_step WHERE route_id = %s", (route_id,))
    n = cur.fetchone()["n"]
    check("步骤已落库（2 条）", n == 2, "实际 " + str(n))
    cur.execute("SELECT step_order, instruction, direction, floor_desc FROM facility_route_step "
                "WHERE route_id = %s ORDER BY step_order", (route_id,))
    rows = cur.fetchall()
    check("步骤内容与提交一致", rows and rows[0]["instruction"] == "进闸后沿通道直行30米"
          and rows[0]["direction"] == "STRAIGHT" and rows[0]["floor_desc"] == "站厅层", rows)
    empty = api.post("/api/v1/admin/routes/%s/steps" % route_id, {"instruction": "  "})
    check("空步骤说明被拒绝", empty.status_code == 400, empty.status_code)

    print("=== 5 上传带 EXIF 的现场照片 ===")
    up = api.s.post(args.base + "/api/v1/admin/media",
                    files={"file": ("field.jpg", jpeg_with_exif(), "image/jpeg")},
                    data={"facilityId": str(facility_id), "routeId": str(route_id)},
                    headers={"X-CSRF-Token": api.csrf}, timeout=40)
    check("上传返回 200", up.status_code == 200, up.text[:200])
    asset_id = asset_code = None
    if up.status_code == 200:
        body = up.json()
        asset_id, asset_code = body.get("assetId"), body.get("assetCode")
        check("响应声明已清理 EXIF 段", body.get("exifSegmentsRemoved") == 1, body)
    cur.execute("SELECT id, asset_code, file_path, file_hash, media_type, exif_removed, "
                "privacy_review_status FROM media_asset WHERE id = %s", (asset_id,))
    asset = cur.fetchone()
    check("照片记录已落库", asset is not None, asset_id)
    if asset:
        check("库里标记 exif_removed=1", int(asset["exif_removed"]) == 1, asset["exif_removed"])
        check("隐私状态默认 PENDING", asset["privacy_review_status"] == "PENDING", asset["privacy_review_status"])
        check("SHA-256 已记录", bool(asset["file_hash"]) and len(str(asset["file_hash"])) == 64, asset["file_hash"])
        disk = media_root / asset["file_path"]
        saved_files.append(disk)
        check("图片文件确实写入磁盘", disk.exists() and disk.stat().st_size > 0, disk)
        if disk.exists():
            raw = disk.read_bytes()
            check("磁盘上的文件已不含 EXIF", b"GPS_LAT" not in raw, len(raw))

    print("=== 6 文件与越权检查 ===")
    bad = api.s.post(args.base + "/api/v1/admin/media",
                     files={"file": ("evil.txt", b"<script>alert(1)</script>", "image/jpeg")},
                     data={"facilityId": str(facility_id)}, headers={"X-CSRF-Token": api.csrf}, timeout=25)
    check("伪装成图片的非图片文件被拒绝", bad.status_code == 400, str(bad.status_code) + " " + bad.text[:120])
    check("匿名访问后台预览被拒绝(401)",
          api.get("/api/v1/admin/media/%s/preview" % asset_id, anon=True).status_code == 401, "")
    admin_view = api.get("/api/v1/admin/media/%s/preview" % asset_id)
    check("管理员可预览未审核照片", admin_view.status_code == 200 and len(admin_view.content) > 0, admin_view.status_code)
    check("预览响应禁止缓存", "no-store" in admin_view.headers.get("Cache-Control", ""),
          admin_view.headers.get("Cache-Control"))
    check("未通过隐私审核时乘客端取不到图(404)",
          api.get("/api/v1/media/%s" % asset_code, anon=True).status_code == 404, "")

    print("=== 7 有未审核照片时不能发布路线 ===")
    cur.execute("SELECT id FROM facility_route_step WHERE route_id = %s ORDER BY step_order LIMIT 1", (route_id,))
    first_step = cur.fetchone()["id"]
    link = api.put("/api/v1/admin/routes/%s/steps/%s" % (route_id, first_step), {"mediaAssetId": asset_id})
    check("步骤关联照片返回 200", link.status_code == 200, link.text[:200])
    early = api.post("/api/v1/admin/routes/%s/publish" % route_id)
    check("存在未审核照片时发布被拒绝", early.status_code == 400, str(early.status_code) + " " + early.text[:160])

    print("=== 8 隐私审核通过后发布路线 ===")
    review = api.post("/api/v1/admin/media/%s/privacy-review" % asset_id,
                      {"decision": "APPROVED", "note": "画面内无乘客正面、无车牌、无内部屏幕"})
    check("隐私审核返回 200", review.status_code == 200, review.text[:200])
    published = api.post("/api/v1/admin/routes/%s/publish" % route_id)
    check("路线发布返回 200", published.status_code == 200, published.text[:200])
    cur.execute("SELECT route_status, published_at FROM facility_route WHERE id = %s", (route_id,))
    rr = cur.fetchone() or {"route_status": "MISSING", "published_at": None}
    check("路线状态已置为 PUBLISHED", rr["route_status"] == "PUBLISHED", rr)
    check("记录了发布时间", rr["published_at"] is not None, rr["published_at"])

    print("=== 9 乘客端确实能读到步骤与照片 ===")
    detail = api.get("/api/v1/facilities/%s" % facility_id, anon=True)
    check("公开设施详情 200", detail.status_code == 200, detail.status_code)
    routes = detail.json().get("routes") if detail.status_code == 200 else []
    check("公开详情包含已发布路线", len(routes) == 1, len(routes))
    if routes:
        steps = routes[0]["steps"]
        check("公开路线包含 2 个步骤", len(steps) == 2, len(steps))
        with_photo = [s for s in steps if s.get("photoUrl")]
        check("步骤带出照片地址", len(with_photo) == 1, [s.get("photoStatus") for s in steps])
        if with_photo:
            got = api.get(with_photo[0]["photoUrl"], anon=True)
            check("乘客端可下载已审核照片", got.status_code == 200 and len(got.content) > 0, got.status_code)

    print("=== 10 驳回后立刻对外不可见 ===")
    reject = api.post("/api/v1/admin/media/%s/privacy-review" % asset_id,
                      {"decision": "REJECTED", "note": "复核发现画面出现乘客正面，需重拍"})
    check("驳回返回 200", reject.status_code == 200, reject.text[:200])
    after = api.get("/api/v1/facilities/%s" % facility_id, anon=True)
    urls = [s["photoUrl"] for r in (after.json().get("routes") or []) for s in r.get("steps", []) if s.get("photoUrl")]
    check("驳回后公开详情不再给出照片地址", urls == [], urls)
    check("驳回后直接请求照片返回 404", api.get("/api/v1/media/%s" % asset_code, anon=True).status_code == 404, "")

    print("=== 11 审计留痕 ===")
    text = api.get("/api/v1/admin/audit-logs?page=0&size=100").text
    for action in ("ROUTE_CREATE", "ROUTE_STEP_ADD", "MEDIA_UPLOAD", "MEDIA_PRIVACY_REVIEW", "ROUTE_PUBLISH"):
        check("操作日志含 " + action, action in text, "未找到")
    check("操作日志不含口令字段", "password_hash" not in text, "")

    if args.keep:
        print("--keep 已指定，保留设施 #%s 与路线 #%s" % (facility_id, route_id))
    else:
        print("=== 12 清理联调数据 ===")
        cur.execute("DELETE FROM facility_route_step WHERE route_id = %s", (route_id,))
        cur.execute("DELETE FROM facility_route WHERE id = %s", (route_id,))
        cur.execute("DELETE FROM media_asset WHERE id = %s", (asset_id,))
        cur.execute("DELETE FROM metro_facility WHERE id = %s", (facility_id,))
        conn.commit()
        cur.execute("SELECT COUNT(*) AS n FROM metro_facility WHERE facility_code = %s", (code,))
        check("测试设施已删除", cur.fetchone()["n"] == 0, "")
        for path in saved_files:
            try:
                if path.exists():
                    path.unlink()
                    print("已删除图片文件 " + str(path))
            except OSError as error:
                print("图片文件删除失败，可手工清理：" + str(error))

    cur.close()
    conn.close()
    passed = sum(1 for _, ok, _ in results if ok)
    print("")
    print("联调结果：通过 %d 项，失败 %d 项" % (passed, len(results) - passed))
    return 1 if passed != len(results) else 0


if __name__ == "__main__":
    sys.exit(main())
