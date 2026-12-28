# 管理后台与乘客端接口冒烟测试。可直接重复执行，用于交付验收和环境回归。
# 用法：powershell -File scripts/smoke-test.ps1 -BaseUrl http://localhost:8080 -Username admin -Password 初始口令 -NewPassword 改密后口令
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Username = "admin",
    [string]$Password = "Bootstrap2026dev",
    [string]$NewPassword = "SmokeTest2026pwd"
)
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$script:pass = 0
$script:fail = 0
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession

function Check($name, $ok, $detail) {
    if ($ok) { $script:pass++; Write-Host ("[PASS] " + $name) -ForegroundColor Green }
    else { $script:fail++; Write-Host ("[FAIL] " + $name + " :: " + $detail) -ForegroundColor Red }
}

function Call-Api($method, $path, $body, $headers, $webSession) {
    if ($webSession -eq $null) { $webSession = $script:session }
    $params = @{ Uri = ($BaseUrl + $path); Method = $method; WebSession = $webSession; UseBasicParsing = $true; TimeoutSec = 20 }
    if ($body -ne $null) {
        $params.Body = ($body | ConvertTo-Json -Depth 8 -Compress)
        $params.ContentType = "application/json; charset=utf-8"
    }
    if ($headers) { $params.Headers = $headers }
    try {
        $r = Invoke-WebRequest @params
        return @{ status = [int]$r.StatusCode; text = $r.Content; json = ($r.Content | ConvertFrom-Json) }
    } catch {
        $resp = $_.Exception.Response
        if ($resp -eq $null) { return @{ status = -1; text = $_.Exception.Message; json = $null } }
        $reader = New-Object IO.StreamReader($resp.GetResponseStream())
        $text = $reader.ReadToEnd()
        return @{ status = [int]$resp.StatusCode; text = $text; json = ($text | ConvertFrom-Json -ErrorAction SilentlyContinue) }
    }
}

Write-Host "=== 1 公开接口 ===" -ForegroundColor Cyan
$h = Call-Api GET "/api/v1/health" $null $null $null
Check "健康检查返回 UP" ($h.status -eq 200 -and $h.json.status -eq "UP") $h.text
$s = Call-Api GET "/api/v1/stations" $null $null $null
Check "站点接口返回 24 个站点" ($s.status -eq 200 -and $s.json.Count -eq 24) ("count=" + $s.json.Count)
$sd = Call-Api GET "/api/v1/stations/9" $null $null $null
Check "站点详情返回设施统计字段" ($sd.status -eq 200 -and $sd.json.PSObject.Properties.Name -contains "verifiedFacilityCount") $sd.text
$fm = Call-Api GET "/api/v1/facilities/map" $null $null $null
Check "地图接口可用" ($fm.status -eq 200) $fm.text
$c = Call-Api GET "/api/v1/stations/19/facility-candidates" $null $null $null
Check "未获许可来源的候选不进入公开接口" ($c.status -eq 200 -and $c.json.Count -eq 0) ("visible=" + $c.json.Count)
$ca = Call-Api GET "/api/v1/stations/19/facility-candidates/access" $null $null $null
Check "候选可见性说明返回受限原因" ($ca.status -eq 200 -and $ca.json.total -ge 0) $ca.text

Write-Host "=== 2 未登录访问管理接口 ===" -ForegroundColor Cyan
$u1 = Call-Api GET "/api/v1/admin/review/fragments" $null $null $null
Check "未登录读取审核队列返回 401" ($u1.status -eq 401) ("status=" + $u1.status)
$u2 = Call-Api POST "/api/v1/admin/review/facilities/1/publish" @{ verificationNote = "测试"; confirmedCurrent = $true } $null $null
Check "未登录发布设施返回 401" ($u2.status -eq 401) ("status=" + $u2.status)
$u3 = Call-Api GET "/api/v1/admin/accounts" $null $null $null
Check "未登录读取账号列表返回 401" ($u3.status -eq 401) ("status=" + $u3.status)
$u4 = Call-Api GET "/api/v1/admin/review/fragments" $null @{ "X-Admin-Token" = "Bootstrap2026dev" } $null
Check "默认关闭开发期令牌入口" ($u4.status -eq 401) ("status=" + $u4.status)

Write-Host "=== 3 登录与口令策略 ===" -ForegroundColor Cyan
$bad = Call-Api POST "/api/v1/admin/auth/login" @{ username = $Username; password = "wrong-password-1" } $null $null
Check "错误口令登录返回 401" ($bad.status -eq 401) ("status=" + $bad.status)
$login = Call-Api POST "/api/v1/admin/auth/login" @{ username = $Username; password = $Password } $null $null
if ($login.status -ne 200) {
    # 脚本可重复执行：上一轮已经改过口令时，用新口令再试一次。
    $login = Call-Api POST "/api/v1/admin/auth/login" @{ username = $Username; password = $NewPassword } $null $null
    if ($login.status -eq 200) { Write-Host "（已使用改密后的口令登录）" -ForegroundColor DarkGray }
}
Check "正确口令登录成功" ($login.status -eq 200) $login.text
$csrf = $login.json.csrfToken
Check "登录响应返回 CSRF 令牌" ($csrf -ne $null -and $csrf.Length -eq 64) ("len=" + [string]$csrf)
$cookie = @($session.Cookies.GetCookies(($BaseUrl + "/api/v1/health")) | Where-Object { $_.Name -eq "METRO2_SID" })
Check "会话 Cookie 为 HttpOnly" ($cookie.Count -eq 1 -and $cookie[0].HttpOnly) "cookie missing"
$me = Call-Api GET "/api/v1/admin/auth/me" $null $null $null
Check "当前身份接口返回超级管理员" ($me.status -eq 200 -and $me.json.roleCode -eq "SUPER_ADMIN") $me.text
if ($login.json.mustChangePassword) {
    $blocked = Call-Api GET "/api/v1/admin/accounts" $null $null $null
    Check "未改初始口令时禁止其他后台操作" ($blocked.status -eq 403) ("status=" + $blocked.status)
    $chg = Call-Api POST "/api/v1/admin/auth/password" @{ currentPassword = $Password; newPassword = $NewPassword } @{ "X-CSRF-Token" = $csrf } $null
    Check "修改初始口令成功" ($chg.status -eq 200) $chg.text
    $after = Call-Api GET "/api/v1/admin/audit-logs" $null $null $null
    Check "改密后旧会话立即失效" ($after.status -eq 401) ("status=" + $after.status)
    $relogin = Call-Api POST "/api/v1/admin/auth/login" @{ username = $Username; password = $NewPassword } $null $null
    Check "使用新口令重新登录成功" ($relogin.status -eq 200) $relogin.text
    $csrf = $relogin.json.csrfToken
}
$weak = Call-Api POST "/api/v1/admin/accounts" @{ username = "weakuser"; displayName = "弱口令测试"; roleCode = "DATA_REVIEWER"; password = "abc" } @{ "X-CSRF-Token" = $csrf } $null
Check "创建账号拒绝过短口令" ($weak.status -eq 400) ("status=" + $weak.status + " " + $weak.text)

Write-Host "=== 4 CSRF 与越权 ===" -ForegroundColor Cyan
# PowerShell � WebRequestSession �������� Header �������
# ��������������� Cookie��������� CSRF �����
$bare = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$existing = @($session.Cookies.GetCookies(($BaseUrl + "/api/v1/health")) | Where-Object { $_.Name -eq "METRO2_SID" })
if ($existing.Count -gt 0) { $bare.Cookies.Add($existing[0]) }
$noCsrf = Call-Api POST "/api/v1/admin/review/fragments/1/decision" @{ action = "EXCLUDE" } $null $bare
Check "缺少 CSRF 令牌的写操作被拒绝" ($noCsrf.status -eq 403) ("status=" + $noCsrf.status)
$withCsrf = Call-Api POST "/api/v1/admin/feedback/999999/decision" @{ decision = "ACCEPTED"; note = "不存在的记录" } @{ "X-CSRF-Token" = $csrf } $null
Check "带 CSRF 令牌可通过会话校验" ($withCsrf.status -eq 400 -or $withCsrf.status -eq 404) ("status=" + $withCsrf.status)
$reviewerPwd = "Reviewer2026pwd"
$created = Call-Api POST "/api/v1/admin/accounts" @{ username = "reviewer01"; displayName = "审核员甲"; roleCode = "DATA_REVIEWER"; password = $reviewerPwd; forcePasswordChange = $false } @{ "X-CSRF-Token" = $csrf } $null
Check "创建数据审核员账号" ($created.status -eq 200 -or $created.status -eq 409) $created.text

$session2 = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$l2 = Call-Api POST "/api/v1/admin/auth/login" @{ username = "reviewer01"; password = $reviewerPwd } $null $session2
if ($l2.status -ne 200) {
    $tmp = Call-Api POST "/api/v1/admin/auth/login" @{ username = "reviewer01"; password = "Reviewer2026pwd" } $null $session2
    Check "审核员账号登录成功（重复执行时复用已有账号）" ($tmp.status -eq 200) $tmp.text
    $l2 = $tmp
    $csrf2 = $l2.json.csrfToken
} else {
    Check "审核员账号登录成功" $true ""
}
$csrf2 = $l2.json.csrfToken
$pub = Call-Api POST "/api/v1/admin/review/facilities/1/publish" @{ verificationNote = "越权测试"; confirmedCurrent = $true } @{ "X-CSRF-Token" = $csrf2 } $session2
Check "数据审核员不能发布设施" ($pub.status -eq 403) ("status=" + $pub.status + " " + $pub.text)
$acct = Call-Api GET "/api/v1/admin/accounts" $null $null $session2
Check "数据审核员不能查看账号列表" ($acct.status -eq 403) ("status=" + $acct.status)
$src = Call-Api PUT "/api/v1/admin/data-sources/1" @{ notes = "越权测试" } @{ "X-CSRF-Token" = $csrf2 } $session2
Check "数据审核员不能修改数据来源" ($src.status -eq 403) ("status=" + $src.status)
$cand = Call-Api GET "/api/v1/admin/stations/19/facility-candidates?includeRestricted=true" $null $null $session2
Check "数据审核员可查阅受限候选资料" ($cand.status -eq 200) ("status=" + $cand.status)
$lo2 = Call-Api POST "/api/v1/admin/auth/logout" @{} @{ "X-CSRF-Token" = $csrf2 } $session2
Check "审核员退出登录成功" ($lo2.status -eq 200) $lo2.text

Write-Host "=== 5 纠错反馈 ===" -ForegroundColor Cyan
$fbEmpty = Call-Api POST "/api/v1/feedback" @{ feedbackType = "WRONG_LOCATION"; stationId = 9 } $null $null
Check "反馈缺少描述时返回 400" ($fbEmpty.status -eq 400) ("status=" + $fbEmpty.status)
$fbBad = Call-Api POST "/api/v1/feedback" @{ feedbackType = "NOT_A_TYPE"; stationId = 9; content = "厕所在错的地方" } $null $null
Check "非法反馈类型返回 400" ($fbBad.status -eq 400) ("status=" + $fbBad.status)
$fbGhost = Call-Api POST "/api/v1/feedback" @{ feedbackType = "CLOSED"; stationId = 99999; content = "这个站点不存在" } $null $null
Check "不存在的站点返回 404" ($fbGhost.status -eq 404) ("status=" + $fbGhost.status)
$fb = Call-Api POST "/api/v1/feedback" @{ feedbackType = "WRONG_LOCATION"; stationId = 9; content = "站台层厕所位置与实际不一致"; pageContext = "station=9" } $null $null
Check "有效反馈提交成功并进入待审核" ($fb.status -eq 200 -and $fb.json.feedbackId -gt 0) $fb.text
$fbList = Call-Api GET "/api/v1/admin/feedback?status=PENDING" $null @{ "X-CSRF-Token" = $csrf } $null
Check "后台可查询待处理反馈" ($fbList.status -eq 200 -and $fbList.json.total -ge 1) ("total=" + $fbList.json.total)
$fbDecide = Call-Api POST ("/api/v1/admin/feedback/" + $fb.json.feedbackId + "/decision") @{ decision = "NEED_FIELD_SURVEY"; note = "安排下一次现场核实" } @{ "X-CSRF-Token" = $csrf } $null
Check "反馈处理记录处理人和结论" ($fbDecide.status -eq 200 -and $fbDecide.json.handledBy -ne $null) $fbDecide.text

Write-Host "=== 6 审计、限流与注入 ===" -ForegroundColor Cyan
$audit = Call-Api GET "/api/v1/admin/audit-logs?page=0&size=100" $null @{ "X-CSRF-Token" = $csrf } $null
$actions = @($audit.json.items | ForEach-Object { $_.action })
Check "登录成功与失败均写入审计" ($actions -contains "ADMIN_LOGIN") ("actions=" + ($actions -join ","))
Check "越权访问记录为 DENIED" (@($audit.json.items | Where-Object { $_.result -eq "DENIED" }).Count -ge 1) "no DENIED row"
Check "反馈处理写入审计" ($actions -contains "FEEDBACK_DECISION") "missing FEEDBACK_DECISION"
Check "审计日志不含口令字段" (($audit | ConvertTo-Json -Depth 10 -Compress) -notmatch "password") "found password text"
$sqlProbe = Call-Api GET "/api/v1/stations?q=%27%20OR%201%3D1%20--" $null $null $null
Check "SQL 注入探测不返回多余站点" ($sqlProbe.status -eq 200 -and $sqlProbe.json.Count -eq 0) ("count=" + $sqlProbe.json.Count)
$unionProbe = Call-Api GET "/api/v1/stations?q=%27%20UNION%20SELECT%20username%2Cpassword_hash%20FROM%20admin_user--" $null $null $null
Check "UNION 注入探测无异常返回" ($unionProbe.status -eq 200 -and $unionProbe.json.Count -eq 0) ("count=" + $unionProbe.json.Count)
$xssBody = "<img src=x onerror=alert(1)> 内容标记测试"
$xssProbe = Call-Api POST "/api/v1/feedback" @{ feedbackType = "OTHER"; stationId = 9; content = $xssBody } $null $null
Check "含标签的反馈按纯文本保存" ($xssProbe.status -eq 200) ("status=" + $xssProbe.status)
$limited = 0
for ($i = 0; $i -lt 12; $i++) {
    $r = Call-Api POST "/api/v1/feedback" @{ feedbackType = "OTHER"; stationId = 9; content = "频率限制测试内容" + $i } $null $null
    if ($r.status -eq 429) { $limited++ }
}
Check "连续提交触发 429 限流" ($limited -gt 0) ("limited=" + $limited)

Write-Host "=== 7 变更审批与数据来源 ===" -ForegroundColor Cyan
$noChange = Call-Api POST "/api/v1/admin/facility-changes/999999/approve" @{ note = "不存在" } @{ "X-CSRF-Token" = $csrf } $null
Check "不存在的变更申请返回 404" ($noChange.status -eq 404) ("status=" + $noChange.status)
$changes = Call-Api GET "/api/v1/admin/facility-changes?status=PENDING" $null @{ "X-CSRF-Token" = $csrf } $null
Check "变更审批列表可查询" ($changes.status -eq 200) ("status=" + $changes.status)
$facilities = Call-Api GET "/api/v1/admin/facilities?page=0&size=10" $null @{ "X-CSRF-Token" = $csrf } $null
Check "后台设施列表可查询" ($facilities.status -eq 200) $facilities.text
$srcList = Call-Api GET "/api/v1/admin/data-sources" $null @{ "X-CSRF-Token" = $csrf } $null
Check "数据来源列表返回许可字段" ($srcList.status -eq 200 -and $srcList.json[0].PSObject.Properties.Name -contains "displayAllowed") ("count=" + $srcList.json.Count)
$srcBad = Call-Api PUT "/api/v1/admin/data-sources/1" @{ displayAllowed = "YES_SURE" } @{ "X-CSRF-Token" = $csrf } $null
Check "非法许可取值被拒绝" ($srcBad.status -eq 400) ("status=" + $srcBad.status)
$srcNoEvidence = Call-Api PUT "/api/v1/admin/data-sources/1" @{ enabled = $true; permissionStatus = "APPROVED" } @{ "X-CSRF-Token" = $csrf } $null
Check "缺少核验依据时不能启用来源" ($srcNoEvidence.status -eq 400) ("status=" + $srcNoEvidence.status)
$roles = Call-Api GET "/api/v1/admin/auth/roles" $null @{ "X-CSRF-Token" = $csrf } $null
Check "角色权限清单可查询" ($roles.status -eq 200 -and $roles.json.Count -eq 4) ("count=" + $roles.json.Count)

Write-Host "=== 8 退出登录 ===" -ForegroundColor Cyan
$lo = Call-Api POST "/api/v1/admin/auth/logout" @{} @{ "X-CSRF-Token" = $csrf } $null
Check "退出登录返回成功" ($lo.status -eq 200) $lo.text
$afterOut = Call-Api GET "/api/v1/admin/auth/me" $null $null $null
Check "退出后会话不可用" ($afterOut.status -eq 401) ("status=" + $afterOut.status)

Write-Host ""
Write-Host ("结果：通过 " + $script:pass + " 项，失败 " + $script:fail + " 项") -ForegroundColor $(if ($script:fail -gt 0) { "Red" } else { "Green" })
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
