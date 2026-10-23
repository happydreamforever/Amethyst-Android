@echo off
setlocal
cd /d "%~dp0"
call gradlew.bat test bundleForLauncher --no-daemon
