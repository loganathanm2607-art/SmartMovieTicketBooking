@echo off
setlocal enabledelayedexpansion

cd /d "%~dp0"

set "JAVA_CMD=java"
where java >nul 2>&1
if errorlevel 1 (
    for /d %%D in ("%LOCALAPPDATA%\Programs\EclipseAdoptium\jdk-*") do (
        if exist "%%D\bin\java.exe" set "JAVA_CMD=%%D\bin\java.exe"
    )
)

if not exist "build\Main.class" (
    call build.bat
    if errorlevel 1 exit /b 1
)

echo Starting Smart Movie Ticket Booking System...
"%JAVA_CMD%" -cp "build;libraries\*" Main
if errorlevel 1 (
    echo.
    echo [ERROR] Application exited with an error.
    pause
)
