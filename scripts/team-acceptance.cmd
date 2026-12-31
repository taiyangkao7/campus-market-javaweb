@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0team-acceptance.ps1"
if errorlevel 1 echo Acceptance stopped. Please check the message above.
pause
