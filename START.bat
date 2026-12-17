@echo off
setlocal
title Inventory Management System
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" %*
set "INVENTORY_EXIT=%ERRORLEVEL%"
echo.
pause
exit /b %INVENTORY_EXIT%
