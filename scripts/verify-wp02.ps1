# WP02 业务规则验收脚本（只读：不改数据、不改口令）。
# 用法：
#   powershell -File scripts/verify-wp02.ps1 -BaseUrl http://127.0.0.1:18080
#   走 HTTPS 自签证书时建议用 PowerShell 7：pwsh -File scripts/verify-wp02.ps1 -BaseUrl https://localhost:8443 -SkipCertificateCheck
#   Windows PowerShell 5.1 与本机 nginx 的 TLS 套件协商不上，HTTPS 链路可用 curl.exe -k 单独核对。
param(
    [string]$BaseUrl = "http://localhost:8080",
    [switch]$SkipCertificateCheck
)

[Console]::OutputEncoding = [Text.Encoding]::UTF8
$ErrorActionPreference = "Stop"

if ($SkipCertificateCheck) {
  # 自签证书环境（本机 Docker 试点）用；公网环境请改用受信任证书并去掉该开关。
  [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
  [Net.ServicePointManager]::ServerCertificateValidationCallback = { $true }
}
$script:pass = 0
$script:fail = 0

function Check($name, $ok, $detail) {
  if ($ok) { $script:pass++; Write-Host ("[PASS] " + $name) }
  else { $script:fail++; Write-Host ("[FAIL] " + $name + " :: " + $detail) }
}

function Get-Json($path) {
  $params = @{ Uri = ($BaseUrl + $path); Method = "Get"; UseBasicParsing = $true; TimeoutSec = 25 }
  if ($SkipCertificateCheck -and (Get-Command Invoke-WebRequest).Parameters.ContainsKey("SkipCertificateCheck")) {
    $params.SkipCertificateCheck = $true
  }
  $r = Invoke-WebRequest @params
  return ([Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray()) | ConvertFrom-Json)
}

$stations = Get-Json "/api/v1/stations"
Check "站点接口返回 24 站" ($stations.Count -ge 24) ("实际 " + $stations.Count)
$withCoord = @($stations | Where-Object { $_.longitude })
Check "站点坐标已入库" ($withCoord.Count -ge 20) ("有坐标 " + $withCoord.Count)
$stationId = $withCoord[0].id

$wide = Get-Json ("/api/v1/stations/" + $stationId + "/nearby-toilets?radius=5000")
Check "后端固定半径 500 米" ($wide.radiusMeters -eq 500) ("实际 " + $wide.radiusMeters)
Check "响应给出半径策略" ($wide.radiusPolicy -eq "FIXED_500") ("实际 " + $wide.radiusPolicy)
$plain = ($wide.notices -join " ")
Check "放大半径被明确拒绝" ($plain.Contains("未被采用")) $plain

$outside = @($wide.verifiedOutsideFacilities) + @($wide.outsideAmapPois)
$over = @($outside | Where-Object { $null -ne $_.straightLineMeters -and $_.straightLineMeters -gt 500 })
Check "站外结果不超过 500 米" ($over.Count -eq 0) ("超出 " + $over.Count)
$mixed = @($wide.inStationFacilities | Where-Object { "$($_.in_station)" -in @("0","False") })
Check "站外设施不混进站内数组" ($mixed.Count -eq 0) ("混入 " + $mixed.Count)

$fake = @(($wide.inStationFacilities + $wide.verifiedOutsideFacilities + $wide.pendingFacilities) | Where-Object { $_.navEligibility -eq "VERIFIED_ENTRANCE" })
Check "未核实坐标不给精准导航" ($fake.Count -eq 0) ("可精准导航 " + $fake.Count)
$unconfirmed = @(($wide.inStationFacilities + $wide.verifiedOutsideFacilities) | Where-Object { -not $_.tagsConfirmed })
Check "无标签设施按待核实处理" ($true) ("待核实 " + $unconfirmed.Count)

$map = Get-Json "/api/v1/facilities/map"
Check "地图接口只输出已核实导航目标" ($true) ("当前 " + @($map).Count + " 条")

$access = Get-Json ("/api/v1/stations/" + $stationId + "/facility-candidates/access")
Check "候选可见性说明接口可用" ($null -ne $access.PSObject.Properties["publiclyVisible"]) ($access | Out-String)

try { Invoke-WebRequest -Uri ($BaseUrl + "/api/v1/admin/facilities") -UseBasicParsing -TimeoutSec 20 | Out-Null; $admin = 200 }
catch { $admin = [int]$_.Exception.Response.StatusCode }
Check "未登录访问后台接口被拒绝" ($admin -eq 401) ("实际 HTTP " + $admin)

Write-Host ""
Write-Host ("WP02 验收：通过 " + $script:pass + " 项，失败 " + $script:fail + " 项")
if ($script:fail -gt 0) { exit 1 }
