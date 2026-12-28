# 地铁厕所查询系统 · 一键部署（Windows / Docker）
# 由 install.bat 调用；也可直接运行 powershell -ExecutionPolicy Bypass -File deploy\install.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$envFile = Join-Path $PSScriptRoot '.env'

function Info($m) { Write-Host $m -ForegroundColor Cyan }
function Ok($m) { Write-Host $m -ForegroundColor Green }
function Warn($m) { Write-Host $m -ForegroundColor Yellow }

Info '=== 1/5 检查 Docker ==='
try {
    $ver = docker version --format '{{.Server.Version}}' 2>$null
    if (-not $ver) { throw 'no engine' }
    Ok ('Docker 引擎就绪：' + $ver)
} catch {
    $dd = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
    if (-not (Test-Path $dd)) {
        Warn '未检测到 Docker Desktop，已打开下载页；安装后重新运行 install.bat。'
        Start-Process 'https://www.docker.com/products/docker-desktop/'
        exit 1
    }
    Info '启动 Docker Desktop ...'
    Start-Process $dd
    $ready = $false
    for ($i = 0; $i -lt 36; $i++) {
        Start-Sleep -Seconds 5
        try { if (docker version --format '{{.Server.Version}}' 2>$null) { $ready = $true; break } } catch { }
    }
    if (-not $ready) { Warn 'Docker 未就绪，请手动启动 Docker Desktop 后重试。'; exit 1 }
    Ok 'Docker 引擎就绪'
}

Info '=== 2/5 准备 deploy\.env ==='
if (-not (Test-Path $envFile)) {
    $txt = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '.env.example'))
    $rnd = -join ((48..57) + (97..122) | Get-Random -Count 20 | ForEach-Object { [char]$_ })
    $txt = $txt -replace 'MYSQL_ROOT_PASSWORD=.*', ('MYSQL_ROOT_PASSWORD=' + $rnd)
    $txt = $txt -replace 'MYSQL_PASSWORD=.*', ('MYSQL_PASSWORD=' + $rnd.Substring(0, 14))
    $txt = $txt -replace 'HTTP_PORT=.*', 'HTTP_PORT=8081'
    [IO.File]::WriteAllText($envFile, $txt)
    Ok '已生成 deploy\.env（数据库口令随机，仅本机使用）'
} else {
    Ok '使用已有 deploy\.env'
}
$cfg = @{}
Get-Content $envFile | ForEach-Object { if ($_ -match '^\s*([A-Za-z0-9_]+)\s*=\s*(.*)$') { $cfg[$matches[1]] = $matches[2] } }
$httpPort = '8081'; if ($cfg['HTTP_PORT']) { $httpPort = $cfg['HTTP_PORT'] }
$rootPw = $cfg['MYSQL_ROOT_PASSWORD']
if (-not $cfg['VITE_AMAP_WEB_KEY']) { Warn '未配置 VITE_AMAP_WEB_KEY，地图不会显示；填好 deploy\.env 后重跑本脚本。' }

Info '=== 3/6 预拉基础镜像（Docker Hub 不通时自动切国内镜像源）==='
$baseImages = @('mysql:8.4','node:20-alpine','nginx:1.27-alpine','maven:3.9.9-eclipse-temurin-11','eclipse-temurin:11-jre')
$mirrors = @('docker.1ms.run','docker.m.daocloud.io','hub.rat.dev')
foreach ($img in $baseImages) {
    if (docker image inspect $img 2>$null) { continue }
    $done = $false
    docker pull $img --quiet 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { $done = $true }
    else {
        foreach ($m in $mirrors) {
            $full = $m + '/library/' + $img
            docker pull $full --quiet 2>$null | Out-Null
            if ($LASTEXITCODE -eq 0) { docker tag $full $img; $done = $true; break }
        }
    }
    if ($done) { Ok ('已就绪 ' + $img) } else { Warn ('拉取失败 ' + $img + '，构建可能报错') }
}

Info '=== 4/6 构建并启动容器（首次约 3-8 分钟）==='
$composeArgs = @('compose','-f','deploy/docker-compose.yml','-f','deploy/docker-compose.http.yml','--env-file','deploy/.env','up','-d','--build')
& docker @composeArgs
if ($LASTEXITCODE -ne 0) { Warn '容器启动失败，请截图上方报错。'; exit 1 }
Ok '容器已启动'

Info '=== 5/6 导入演示数据 ==='
$healthy = $false
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 3
    $st = docker inspect -f '{{.State.Health.Status}}' metro2-toilet-mysql 2>$null
    if ($st -eq 'healthy') { $healthy = $true; break }
}
if (-not $healthy) { Warn 'MySQL 未就绪，跳过导入。'; exit 1 }
$sqlFile = Join-Path $PSScriptRoot 'demo-data.sql'
if (Test-Path $sqlFile) {
    Get-Content $sqlFile -Raw -Encoding UTF8 | docker exec -i metro2-toilet-mysql mysql -uroot -p$rootPw metro2_toilet 2>$null
    Ok '演示数据已导入（24 站坐标 + 36 条官方候选）'
}
docker restart metro2-toilet-backend | Out-Null
Info '等待后端完成管理员初始化（15 秒）...'
Start-Sleep -Seconds 15

Info '=== 6/6 访问地址 ==='
$ips = (Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.IPAddress -notlike '172.*' }).IPAddress
Ok ('本机：http://localhost:' + $httpPort + '/')
foreach ($ip in $ips) { Ok ('手机/局域网：http://' + $ip + ':' + $httpPort + '/') }
Info '后台：页面右上「数据后台」，账号见 deploy\.env 的 ADMIN_BOOTSTRAP_USERNAME'
Info '外网演示：运行 tunnel.bat 生成公网 https 网址'
$h = $null
try { $h = Invoke-RestMethod ('http://localhost:' + $httpPort + '/api/v1/health') -TimeoutSec 10 } catch { }
if ($h) { Ok ('健康检查通过：' + $h.status) } else { Warn '接口暂未响应，稍后刷新页面，或看 docker logs metro2-toilet-backend' }