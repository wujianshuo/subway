@echo off
chcp 65001 >nul
title metro2-toilet one-click deploy
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy\install.ps1"
echo.
pause