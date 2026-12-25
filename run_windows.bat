@echo off
cd /d "%~dp0"
echo Starting KeepConnect Pro for Windows...
call gradlew.bat run --no-daemon
if %ERRORLEVEL% neq 0 (
    echo.
    echo Launch failed with exit code %ERRORLEVEL%.
    pause
)
