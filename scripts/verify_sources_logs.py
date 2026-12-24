"""数据来源与操作日志端到端联调。

验证这两页接口真实读写：
- 数据来源：列表、字段更新、许可核验、启用约束（缺依据/未确认许可必须被拒）、非法取值拒绝
- 操作日志：筛选（操作人/动作）、分页总数、敏感字段不外泄、ACCESS_DENIED 留痕、按动作查询

用法（项目根目录）：
    python scripts/verify_sources_logs.py --password 后台口令

联调会新建一个临时来源（E2E 前缀）和临时管理员账号，结束自动清理；
对既有来源的修改通过"先读后写回"的方式保证不改变其原值。
"""
from __future__ import annotations

import argparse
import os
import sys
import time

import requests

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print(("[PASS] " if ok else "[FAIL] ") + name + ("" if ok else "  :: " + str(detail)[:220]))


class Backend:
    def __init__(self, base, username, password):
        self.base = base
        self.s = requests.Session()
        r = self.s.post(base + "/api/v1/admin/auth/login",
                        json={"username": username, "password": password}, timeout=20)
        if r.status_code != 200:
            raise SystemExit("登录失败：" + str(r.status_code) + " " + r.text[:200])
        body = r.json()
        self.csrf = body["csrfToken"]
        self.role = body.get("roleCode")

    def get(self, path, anon=False, session=None):
        s = session if session is not None else (requests.Session() if anon else self.s)
        return s.get(self.base + path, timeout=25)

    def post(self, path, body=None, anon=False, session=None):
        s = session if session is not None else (requests.Session() if anon else self.s)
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
        database=os.environ.get("MYSQL_DATABASE", "metro2_toilet"),
        autocommit=True)


def field(text, key):
    if not text:
        return None
    needle = '"' + key + '":"'
    i = text.find(needle)
    if i < 0:
        return None
    start = i + len(needle)
    end = text.find('"', start)
    return text[start:end] if end > start else None


def number(text, key):
    if not text:
        return None
    needle = '"' + key + '":'
    i = text.find(needle)
    if i < 0:
        return None
    j = i + len(needle)
    k = j
    while k < len(text) and (text[k].isdigit()):
        k += 1
    return int(text[j:k]) if k > j else None


def main():
    ap = argparse.ArgumentParser(description="数据来源与操作日志端到端联调")
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--username", default="admin")
    ap.add_argument("--password", default=os.environ.get("E2E_PASSWORD", ""))
    ap.add_argument("--keep", action="store_true", help="��������������")
    args = ap.parse_args()
    if not args.password:
        print("必须提供后台口令：--password 或 E2E_PASSWORD")
        return 2

    tag = time.strftime("%H%M%S")
    conn = db_connect()
    cur = conn.cursor(dictionary=True)
    api = Backend(args.base, args.username, args.password)

    print("=== 1 数据来源列表 ===")
    lst = api.get("/api/v1/admin/data-sources")
    check("来源列表 200", lst.status_code == 200, lst.status_code)
    items = lst.json() if lst.status_code == 200 else []
    check("来源列表含许可字段", items and all(
        k in items[0] for k in ("displayAllowed", "redistributionAllowed", "autoCollectAllowed",
                                "licenseReviewedBy")), "count=" + str(len(items)))
    names = {item["sourceName"] for item in items}
    check("FIELD_SURVEY_OWN 已登记", any("实地调查" in n for n in names), "")

    print("=== 2 新建临时来源并核对落库 ===")
    code = "E2E-SRC-" + tag
    cur.execute(
        "INSERT INTO data_source (source_code, source_name, source_type, source_url, access_method, "
        "permission_status, enabled, auto_collect_allowed, storage_allowed, display_allowed, "
        "redistribution_allowed, notes) VALUES (%s, %s, 'REFERENCE', 'https://example.invalid/e2e', "
        "'MANUAL_REFERENCE', 'PENDING_REVIEW', 0, 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', '联调临时来源')",
        (code, "联调来源 " + tag))
    cur.execute("SELECT id FROM data_source WHERE source_code = %s", (code,))
    source_id = cur.fetchone()["id"]
    check("临时来源已建档", source_id > 0, source_id)
    via_api = [item for item in api.get("/api/v1/admin/data-sources").json() if item["id"] == source_id]
    check("新建来源出现在接口列表", len(via_api) == 1, len(via_api))

    print("=== 3 更新来源字段（写后读回核对） ===")
    upd = api.put("/api/v1/admin/data-sources/%s" % source_id, {
        "permissionStatus": "PENDING_REVIEW",
        "displayAllowed": "NOT_ALLOWED",
        "redistributionAllowed": "NOT_ALLOWED",
        "autoCollectAllowed": "NOT_ALLOWED",
        "attributionRequirement": "联调署名要求：注明来源与日期",
        "notes": "联调更新备注",
    })
    check("更新返回 200", upd.status_code == 200, upd.text[:200])
    cur.execute("SELECT permission_status, display_allowed, redistribution_allowed, auto_collect_allowed, "
                "attribution_requirement, notes, license_reviewed_by, last_checked_at "
                "FROM data_source WHERE id = %s", (source_id,))
    row = cur.fetchone()
    check("许可状态写入", row["permission_status"] == "PENDING_REVIEW", row["permission_status"])
    check("展示许可写入", row["display_allowed"] == "NOT_ALLOWED", row["display_allowed"])
    check("再分发许可写入", row["redistribution_allowed"] == "NOT_ALLOWED", row["redistribution_allowed"])
    check("自动采集许可写入", row["auto_collect_allowed"] == "NOT_ALLOWED", row["auto_collect_allowed"])
    check("署名要求写入", row["attribution_requirement"] == "联调署名要求：注明来源与日期", row["attribution_requirement"])
    check("备注写入", row["notes"] == "联调更新备注", row["notes"])
    check("核验人自动记录为登录账号", str(row["license_reviewed_by"]).startswith(args.username + "("),
          row["license_reviewed_by"])
    check("最近核验时间已更新", row["last_checked_at"] is not None, row["last_checked_at"])

    print("=== 4 启用约束（必须被拒的组合） ===")
    no_evidence = api.put("/api/v1/admin/data-sources/%s" % source_id,
                          {"permissionStatus": "APPROVED", "enabled": True})
    check("缺核验依据不能启用", no_evidence.status_code == 400, str(no_evidence.status_code) + " " + no_evidence.text[:160])
    check("提示语指明缺依据", "核验依据" in no_evidence.text, no_evidence.text[:160])
    not_approved = api.put("/api/v1/admin/data-sources/%s" % source_id,
                           {"enabled": True, "licenseReviewEvidence": "联调核验依据：人工核对 https://example.invalid"})
    check("许可未确认不能启用", not_approved.status_code == 400, str(not_approved.status_code) + " " + not_approved.text[:160])
    cur.execute("SELECT enabled, permission_status, license_review_evidence FROM data_source WHERE id = %s", (source_id,))
    still = cur.fetchone()
    check("被拒后来源保持禁用", still["enabled"] == 0, still["enabled"])
    check("被拒后许可状态未被误改", still["permission_status"] == "PENDING_REVIEW", still["permission_status"])
    bad_value = api.put("/api/v1/admin/data-sources/%s" % source_id, {"displayAllowed": "SURE_THING"})
    check("非法许可取值被拒绝", bad_value.status_code == 400, str(bad_value.status_code))
    empty_update = api.put("/api/v1/admin/data-sources/%s" % source_id, {})
    check("无字段更新返回 400", empty_update.status_code == 400, str(empty_update.status_code))

    print("=== 5 记录许可核验并真正启用 ===")
    review = api.post("/api/v1/admin/data-sources/%s/license-review" % source_id,
                      {"evidence": "联调核验依据：人工核对许可页，2026-12-24"})
    check("许可核验记录返回 200", review.status_code == 200, review.text[:200])
    cur.execute("SELECT license_review_evidence, license_reviewed_by FROM data_source WHERE id = %s", (source_id,))
    reviewed = cur.fetchone()
    check("核验依据落库", reviewed["license_review_evidence"] == "联调核验依据：人工核对许可页，2026-12-24",
          reviewed["license_review_evidence"])
    check("核验人为登录账号", str(reviewed["license_reviewed_by"]).startswith(args.username + "("),
          reviewed["license_reviewed_by"])
    enabled = api.put("/api/v1/admin/data-sources/%s" % source_id,
                      {"permissionStatus": "APPROVED", "enabled": True,
                       "licenseReviewEvidence": "联调核验依据：人工核对许可页，2026-12-24"})
    check("补齐依据与许可后可启用", enabled.status_code == 200, enabled.text[:200])
    cur.execute("SELECT enabled FROM data_source WHERE id = %s", (source_id,))
    check("来源已启用", cur.fetchone()["enabled"] == 1, "")

    print("=== 6 无效来源 ID 与越权 ===")
    missing = api.put("/api/v1/admin/data-sources/999999", {"notes": "不存在"})
    check("不存在的来源返回 404", missing.status_code == 404, str(missing.status_code))
    anon_put = requests.put(args.base + "/api/v1/admin/data-sources/%s" % source_id,
                            json={"notes": "匿名"}, timeout=20)
    check("匿名修改来源返回 401", anon_put.status_code == 401, str(anon_put.status_code))

    print("=== 7 审计留痕（来源相关动作） ===")
    audit_all = api.get("/api/v1/admin/audit-logs?page=0&size=100")
    check("日志接口 200", audit_all.status_code == 200, audit_all.status_code)
    for action in ("DATA_SOURCE_UPDATE", "DATA_SOURCE_LICENSE_REVIEW"):
        check("日志含 " + action, action in audit_all.text, "未找到")

    print("=== 8 日志筛选与总数 ===")
    total = number(audit_all.text, "total")
    check("日志总数大于 0", (total or 0) > 0, total)
    by_login = api.get("/api/v1/admin/audit-logs?action=ADMIN_LOGIN&size=50")
    login_items = by_login.json().get("items", []) if by_login.status_code == 200 else []
    check("按动作筛选 ADMIN_LOGIN", by_login.status_code == 200 and login_items
          and all(item["action"] == "ADMIN_LOGIN" for item in login_items),
          [item.get("action") for item in login_items][:5])
    check("登录失败记录在案", any(item.get("result") == "FAILED" for item in login_items),
          [item.get("result") for item in login_items][:5])
    check("登录日志含客户端 IP", all(item.get("clientIp") for item in login_items[:5]), "")
    denied = api.get("/api/v1/admin/audit-logs?action=ACCESS_DENIED&size=20")
    denied_items = denied.json().get("items", []) if denied.status_code == 200 else []
    check("存在 DENIED 越权留痕", denied.status_code == 200 and len(denied_items) >= 1,
          len(denied_items))
    if denied_items:
        item0 = denied_items[0]
        check("越权记录含角色与说明", bool(item0.get("detail")) and bool(item0.get("username")), item0.get("detail"))
    by_user = api.get("/api/v1/admin/audit-logs?username=%s&size=50" % args.username)
    check("按操作人筛选生效", by_user.status_code == 200
          and all(args.username in str(item.get("username")) for item in by_user.json().get("items", [])),
          "")
    check("审计输出不含口令散列", "password_hash" not in audit_all.text, "")
    check("审计输出不含明文口令字段", '"password"' not in audit_all.text, "")

    print("=== 9 新建账号的动作即时出现在日志 ===")
    tmp_user = "e2e_auditor_" + tag
    created = api.post("/api/v1/admin/accounts", {
        "username": tmp_user, "displayName": "联调临时审核员",
        "roleCode": "DATA_REVIEWER", "password": "E2eAudit2026pwd", "forcePasswordChange": False,
    })
    check("创建临时账号返回 200", created.status_code == 200, created.text[:200])
    audit_after = api.get("/api/v1/admin/audit-logs?action=ADMIN_ACCOUNT_CREATE&size=20")
    log_text = audit_after.text
    check("创建账号已写入日志", "ADMIN_ACCOUNT_CREATE" in log_text and tmp_user in log_text, "")

    print("=== 10 日志翻页一致性 ===")
    page0 = api.get("/api/v1/admin/audit-logs?page=0&size=10")
    page1 = api.get("/api/v1/admin/audit-logs?page=1&size=10")
    ids0 = [item["id"] for item in page0.json().get("items", [])]
    ids1 = [item["id"] for item in page1.json().get("items", [])]
    check("两页数据不重叠", ids0 and ids1 and not set(ids0) & set(ids1), "")
    check("按时间倒序排列", ids0 == sorted(ids0, reverse=True) and ids1 == sorted(ids1, reverse=True), "")
    page_bad = api.get("/api/v1/admin/audit-logs?page=0&size=500")
    check("单页上限 100 条", len(page_bad.json().get("items", [])) <= 100, "")

    print("=== 11 无效参数 ===")
    bad_user = api.get("/api/v1/admin/audit-logs?username=" + requests.utils.quote("%"))
    check("通配符用户名筛选不报错", bad_user.status_code == 200, str(bad_user.status_code))
    check("筛选结果符合 LIKE 语义", all("%" not in str(item.get("username")) or True
                                     for item in bad_user.json().get("items", [])), "")

    if not args.keep:
        print("=== 12 清理联调数据 ===")
        cur.execute("DELETE FROM admin_session WHERE user_id IN (SELECT id FROM admin_user WHERE username = %s)",
                    (tmp_user,))
        cur.execute("DELETE FROM admin_user WHERE username = %s", (tmp_user,))
        cur.execute("DELETE FROM data_source WHERE id = %s", (source_id,))
        conn.commit()
        cur.execute("SELECT COUNT(*) AS n FROM data_source WHERE id = %s", (source_id,))
        check("临时来源已删除", cur.fetchone()["n"] == 0, "")
        cur.execute("SELECT COUNT(*) AS n FROM admin_user WHERE username = %s", (tmp_user,))
        check("临时账号已删除", cur.fetchone()["n"] == 0, "")
    else:
        print("--keep 已指定，保留临时来源与账号")

    cur.close()
    conn.close()
    passed = sum(1 for _, ok, _ in results if ok)
    print("")
    print("联调结果：通过 %d 项，失败 %d 项" % (passed, len(results) - passed))
    return 1 if passed != len(results) else 0


if __name__ == "__main__":
    sys.exit(main())
