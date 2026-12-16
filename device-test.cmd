@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run-device-tests.ps1" %*
exit /b %ERRORLEVEL%
