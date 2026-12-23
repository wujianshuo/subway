[CmdletBinding()]
param(
    [string]$ContainerName = 'metro2-toilet-mysql',
    [string]$MysqlHost = '127.0.0.1',
    [int]$MysqlPort = 3307,
    [string]$MysqlUser = 'metro2_app',
    [string]$Database = 'metro2_toilet'
)

$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $ProjectRoot

function Convert-SecureStringToPlainText([Security.SecureString]$SecureValue) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecureValue)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

Write-Host '=== V0.4 历史候选资料导入 ===' -ForegroundColor Cyan
Write-Host '此操作只导入历史候选，不会创建正式厕所设施，也不会创建导航坐标。'

$container = docker inspect $ContainerName 2>$null | ConvertFrom-Json
if (-not $container) {
    throw "找不到 MySQL 容器 $ContainerName。请先启动 Docker Compose。"
}

$rootSecure = Read-Host '请输入 MySQL root 密码（不会写入项目文件）' -AsSecureString
$rootPassword = Convert-SecureStringToPlainText $rootSecure
try {
    $migrationPath = Join-Path $ProjectRoot 'database/init/005_facility_source_candidate.sql'
    $migrationSql = [System.IO.File]::ReadAllText($migrationPath, [System.Text.Encoding]::UTF8)
    Write-Host '正在执行数据库迁移 005...'
    $migrationSql | docker exec -i --env "MYSQL_PWD=$rootPassword" $ContainerName mysql -uroot --default-character-set=utf8mb4
    if ($LASTEXITCODE -ne 0) { throw '数据库迁移失败，请检查 Docker/MySQL 输出。' }
}
finally {
    $rootPassword = $null
    Remove-Variable rootSecure -ErrorAction SilentlyContinue
}

$appSecure = Read-Host "请输入 MySQL 应用用户 $MysqlUser 的密码" -AsSecureString
$appPassword = Convert-SecureStringToPlainText $appSecure
$env:MYSQL_HOST = $MysqlHost
$env:MYSQL_PORT = [string]$MysqlPort
$env:MYSQL_USER = $MysqlUser
$env:MYSQL_PASSWORD = $appPassword
$env:MYSQL_DATABASE = $Database
try {
    Write-Host '正在预览36条历史候选记录...' -ForegroundColor Cyan
    python -m crawler.import_facility_candidates --dry-run
    if ($LASTEXITCODE -ne 0) { throw '候选数据预览失败。' }

    $confirmation = Read-Host '确认导入候选表？请输入 IMPORT-HISTORICAL-CANDIDATES 继续'
    if ($confirmation -cne 'IMPORT-HISTORICAL-CANDIDATES') {
        Write-Host '已取消导入；数据库候选表未写入。' -ForegroundColor Yellow
        return
    }

    python -m crawler.import_facility_candidates --apply
    if ($LASTEXITCODE -ne 0) { throw '候选数据导入失败，请检查 MySQL 配置与迁移状态。' }
    Write-Host '导入完成。请重启 Spring Boot 后端，再刷新前端。' -ForegroundColor Green
}
finally {
    Remove-Item Env:MYSQL_HOST, Env:MYSQL_PORT, Env:MYSQL_USER, Env:MYSQL_PASSWORD, Env:MYSQL_DATABASE -ErrorAction SilentlyContinue
    $appPassword = $null
    Remove-Variable appSecure -ErrorAction SilentlyContinue
}
