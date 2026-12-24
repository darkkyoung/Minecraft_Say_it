@echo off
title FILAMENT Test Hub - 26.4 Update
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Update-Filament.ps1"
echo.
pause
