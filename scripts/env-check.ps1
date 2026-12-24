# å€å‘ç¯åƒæ€æ¥ã‚éé¹ç®è¤å¥å·çˆæ¬åŒå…é€éç®ïŒçºä€äˆç´æ¥è´æçºä€äˆã‚
# ç¨æ•ïšpowershell -File scripts/env-check.ps1
$ErrorActionPreference = "Continue"
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$problems = @()
$warnings = @()

function Test-Tool($name, $command, $minHint) {
    $found = Get-Command $command -ErrorAction SilentlyContinue
    if ($found) {
        $version = (& $command --version 2>&1 | Select-Object -First 1)
        if (-not $version) { $version = (& $command -version 2>&1 | Select-Object -First 1) }
        Write-Host ("[OK]   " + $name + " :: " + $version) -ForegroundColor Green
    } else {
        Write-Host ("[çºå±] " + $name + " :: " + $minHint) -ForegroundColor Red
        $script:problems += $name
    }
}

Write-Host "=== å…é€å¥å· ===" -ForegroundColor Cyan
Test-Tool "Java JDK 8 æ– 11/17" "java" "åºè® Temurin JDK 11ïˆæ„åºä§ç©äº Java 8 å—è‚çï‰"
Test-Tool "Node.js 20+" "node" "åç¯æ„åºåŒå‹æ‹èšæ¬é€è"
Test-Tool "npm" "npm" "é Node.js å‰è…"
Test-Tool "Python 3.11+" "python" "æ°æ®é‡é†äæ¡éŒæ¡å—é€è"
Test-Tool "Git" "git" "å†æ¯äæä¤é€è"

Write-Host "=== å¯é‰å¥å· ===" -ForegroundColor Cyan
$mvn = Get-Command mvn -ErrorAction SilentlyContinue
if ($mvn) { Write-Host "[OK]   MavenïˆäŸå¯ç´æ¥ä¿ç¨ä“å“å…ç„ mvnwï‰" -ForegroundColor Green }
else { Write-Host "[æçº] æªå‰è… Mavenã‚ä¿ç¨ä“å“æ¹ç®å•ç„ ./mvnw å³å¯æ„åºåç¯ã‚" -ForegroundColor Yellow }
$docker = Get-Command docker -ErrorAction SilentlyContinue
if ($docker) {
    $running = docker info --format "{{.ServerVersion}}" 2>$null
    if ($running) { Write-Host ("[OK]   Docker " + $running) -ForegroundColor Green }
    else { Write-Host "[æçº] Docker å²å‰è…ä†åˆæ¤è›ç‹æªèèŒïŒé€èå¯å¨ Docker Desktop åæè½è‘å¹å¨çˆ MySQLã‚" -ForegroundColor Yellow; $script:warnings += "Docker æªèèŒ" }
} else {
    Write-Host "[æçº] æªå‰è… Dockerã‚å¯æ¹ç¨æ¬æº MySQL 8ïŒç¯å£åŒå“åæ‰ deploy/.env è¾ç®ã‚" -ForegroundColor Yellow
}

Write-Host "=== åç¯èéšæ§ ===" -ForegroundColor Cyan
try {
    $health = Invoke-RestMethod -Uri "http://localhost:8080/api/v1/health" -TimeoutSec 5
    Write-Host ("[OK]   åç¯å²å¯å¨ïš" + $health.status + " " + $health.service) -ForegroundColor Green
} catch {
    Write-Host "[æçº] æ¬æº 8080 æªæ€æ‹å°åç¯æå¡ã‚æ‰ README ç¬ 4 è‚å¯å¨åç¯ã‚" -ForegroundColor Yellow
}

Write-Host "=== æ°æ®å“ ===" -ForegroundColor Cyan
$dbUp = $false
try {
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        $container = docker ps --format "{{.Names}}" 2>$null | Where-Object { $_ -eq "metro2-toilet-mysql" }
        if ($container) { Write-Host "[OK]   MySQL å¹å¨ metro2-toilet-mysql æ£å¨èèŒ" -ForegroundColor Green; $dbUp = $true }
    }
} catch { }
if ($dbUp) {
    $dbEnv = "deploy\.env"
    if (Test-Path $dbEnv) {
        $content = Get-Content $dbEnv -Raw
        if ($content -match "change_me") { Write-Host "[è¦åŠ] deploy/.env äå¨ä¿ç¨çºä‹å£ä¤ïŒæ£åç¯åƒå…é»ä®æ¹ã‚" -ForegroundColor Yellow; $script:warnings += "é˜è¤å£ä¤" }
        if ($content -match "ADMIN_BOOTSTRAP_USERNAME=\s*$") { Write-Host "[æçº] æªè¾ç®åå‹ç¡ç†å˜è¦å·ïŒåå°æ æ•ç»å•ã‚è·å« ADMIN_BOOTSTRAP_USERNAME/PASSWORDã‚" -ForegroundColor Yellow }
    } else {
        Write-Host "[æçº] æªæ¾å° deploy/.envã‚è·åå¶ deploy/.env.example åå«å™ã‚" -ForegroundColor Yellow
    }
} else {
    Write-Host "[æçº] æªå‘ç°èèŒä­ç„ MySQL å¹å¨ã‚æ§èŒïšdocker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml --env-file deploy/.env up -d mysql" -ForegroundColor Yellow
}

Write-Host "=== ææŸæ‡ä¶æ¯å¦è«ç³å¥çˆæ¬ç¡ç† ===" -ForegroundColor Cyan
$tracked = git ls-files 2>$null | Where-Object { $_ -match "(^|/).env$" -or $_ -match "amap.local.js$" }
if ($tracked) { Write-Host ("[ä¥é] ä¥ä‹æ‡ä¶äå”æä¤ïš" + ($tracked -join ", ")) -ForegroundColor Red; $script:problems += "æä¤ä†éç®æ‡ä¶" }
else { Write-Host "[OK]   æªå‘ç°å²æä¤ç„å†é¥éç®æ‡ä¶" -ForegroundColor Green }

Write-Host ""
if ($problems.Count -eq 0 -and $warnings.Count -eq 0) { Write-Host "ç¯åƒæ€æ¥éšè‡ã‚" -ForegroundColor Green }
if ($warnings.Count -gt 0) { Write-Host ("é€èå³æ¨ïš" + ($warnings -join "ã")) -ForegroundColor Yellow }
if ($problems.Count -gt 0) { Write-Host ("å…é»åˆè£å³ïš" + ($problems -join "ã")) -ForegroundColor Red; exit 1 }
exit 0
