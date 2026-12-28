@echo off
chcp 65001 >nul
title metro2-toilet setup
echo ================================================
echo   地铁厕所查询系统 - 环境安装向导
echo ================================================
echo.
echo 本向导会：
echo   1. 检查/启动 Docker Desktop
echo   2. 创建 deploy\.env 配置文件
echo   3. 构建并启动 MySQL + 后端 + 前端 三个容器
echo   4. 导入数据快照 seed-data.sql
echo   5. 显示访问地址
echo.
set /p CONT=按回车开始...
echo.
echo [1/4] 检查 Docker...
docker info >nul 2>&1
if errorlevel 1 (
  if not exist "%ProgramFiles%\Docker\Docker\Docker Desktop.exe" (
    echo   未检测到 Docker Desktop，正在打开下载页...
    start https://www.docker.com/products/docker-desktop/
    echo   安装完成后重新双击 install.bat。
    pause
    exit /b 1
  )
  echo   启动 Docker Desktop 并等待引擎就绪...
  start "" "%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
  set /a tries=0
  :waitloop
  timeout /t 5 /nobreak >nul
  docker info >nul 2>&1
  if errorlevel 1 (
    set /a tries+=1
    if %tries% lss 18 goto waitloop
    echo   Docker 未能就绪，请手动启动 Docker Desktop 后重试。
    pause
    exit /b 1
  )
)
echo   Docker OK。
echo.
echo [2/4] 生成配置文件 deploy\.env ...
if exist deploy\.env (echo   已存在，跳过。) else (copy deploy\.env.example deploy\.env >nul && echo   已创建。如有高德 JS Key 请编辑 deploy\.env 填入 VITE_AMAP_WEB_KEY / VITE_AMAP_SECURITY_CODE。)
echo.
echo [3/4] 构建并启动容器（首次约需几分钟）...
docker compose --env-file deploy/.env -f deploy/docker-compose.full.yml up -d --build
if errorlevel 1 (echo   启动失败，请截图上方报错。& pause & exit /b 1)
echo.
echo [4/4] 导入数据快照...
timeout /t 8 /nobreak >nul
docker compose --env-file deploy/.env -f deploy/docker-compose.full.yml restart backend
timeout /t 10 /nobreak >nul
docker exec -i metro2-toilet-mysql mysql -uroot -p957823 metro2_toilet < deploy\seed-data.sql >nul 2>&1
echo   完成。
echo.
echo ================================================
echo   启动完成！
echo   本机访问: http://localhost:8081/
echo   手机访问: http://本机IP:8081/  （IP 见下）
ipconfig | findstr /i "IPv4"
echo   后台账号: admin / 957823
echo   外网访问: 运行 tunnel.bat 生成 https 网址
echo ================================================
pause