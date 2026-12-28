# 启动前端开发服务器（后台运行），日志写入 logs\frontend.out。
# 用法：powershell -File scripts/start-frontend.ps1
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$root = Split-Path -Parent $PSScriptRoot
$fe = Join-Path $root "frontend"
$log = Join-Path $root "logs\frontend.out"
$q2 = [char]34
New-Item -ItemType Directory -Force -Path (Split-Path $log) | Out-Null
if (-not (Test-Path (Join-Path $fe "node_modules"))) { Write-Error "缺少 node_modules，请先在 frontend 目录执行 npm ci。"; exit 1 }
$cmdExe = Join-Path $env:SystemRoot "System32\cmd.exe"
$argList = "/c npm run dev > " + $q2 + $log + $q2 + " 2>&1"
Start-Process -FilePath $cmdExe -ArgumentList $argList -WindowStyle Hidden -WorkingDirectory $fe
for ($i = 0; $i -lt 15; $i++) {
    Start-Sleep -Seconds 2
    try {
        $page = Invoke-WebRequest -Uri "http://localhost:5173/" -UseBasicParsing -TimeoutSec 5
        $api = Invoke-WebRequest -Uri "http://localhost:5173/api/v1/stations" -UseBasicParsing -TimeoutSec 8
        $count = ($api.Content | ConvertFrom-Json).Count
        Write-Host ("前端已启动 http://localhost:5173 （页面 " + $page.StatusCode + "，代理接口返回 " + $count + " 个站点）") -ForegroundColor Green
        exit 0
    } catch { }
}
Write-Error "前端 30 秒内未就绪，查看 logs\frontend.out"
exit 1