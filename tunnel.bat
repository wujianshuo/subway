@echo off
chcp 65001 >nul
echo 手机外网访问 - Cloudflare 穿透
if not exist cloudflared.exe (
  echo 首次运行，下载 cloudflared...
  curl -L -o cloudflared.exe https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe
)
echo 保持本窗口开启；下方 https 网址即手机可访问地址
cloudflared.exe tunnel --url http://localhost:8081
pause