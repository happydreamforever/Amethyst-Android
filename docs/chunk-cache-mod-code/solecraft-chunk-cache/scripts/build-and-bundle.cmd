@echo off
setlocal
cd /d "%~dp0.."
call gradlew.bat test bundleForLauncher --no-daemon
if errorlevel 1 exit /b 1
echo Cache tests passed. The companion mod is bundled for the next APK build.
