# 启动后端（开发用）。缺参数时直接说明缺什么，不静默失败。
# 用法：powershell -File scripts/run-backend.ps1 [-RateLimitOff] [-Jar <路径>]
param(
    [switch]$RateLimitOff,
    [string]$Jar = "",
    [string]$DbUrl = "jdbc:mysql://localhost:3307/metro2_toilet?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false",
    [string]$DbUser = "metro2_app",
    [string]$DbPassword = "",
    [string]$Profile = "dev"
)
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$root = Split-Path -Parent $PSScriptRoot
if (-not $Jar) { $Jar = Join-Path $root "backend\target\metro2-toilet-backend-0.5.0-java8-SNAPSHOT.jar" }
if (-not (Test-Path $Jar)) { Write-Error "找不到后端 jar：$Jar。先执行 backend/mvnw -DskipTests package。"; exit 1 }
if (-not $DbPassword) { $DbPassword = $env:DB_PASSWORD }
if (-not $DbPassword) { Write-Error "缺少数据库口令。请传 -DbPassword 或先设置环境变量 DB_PASSWORD。"; exit 1 }

New-Item -ItemType Directory -Force -Path (Join-Path $root "logs"), (Join-Path $root "data\media") | Out-Null
$env:DB_URL = $DbUrl
$env:DB_USERNAME = $DbUser
$env:DB_PASSWORD = $DbPassword
$env:SPRING_PROFILES_ACTIVE = $Profile
$env:APP_ENV = $Profile
$env:MEDIA_ROOT = Join-Path $root "data\media"
if ($RateLimitOff) {
    $env:RATE_LIMIT_PUBLIC = "1000000"
    $env:RATE_LIMIT_ADMIN = "1000000"
    Write-Host "已临时放宽接口限流，仅用于压测；正常启动不要加 -RateLimitOff。" -ForegroundColor Yellow
}
Set-Location (Join-Path $root "backend")
$out = Join-Path $root "logs\backend.out"
$err = Join-Path $root "logs\backend.err"
Start-Process -FilePath "java" -ArgumentList @("-Dfile.encoding=UTF-8", "-jar", $Jar) -WindowStyle Hidden -RedirectStandardOutput $out -RedirectStandardError $err
Write-Host "后端已在后台启动，日志：logs\backend.out"
for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Seconds 2
    try { $health = Invoke-RestMethod -Uri "http://localhost:8080/api/v1/health" -TimeoutSec 3; Write-Host ("健康检查：" + $health.status) -ForegroundColor Green; exit 0 } catch { }
}
Write-Error "后端 40 秒内未就绪，请查看 logs\backend.out"
exit 1