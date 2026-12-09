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

call build.bat
if errorlevel 1 exit /b 1

echo Starting Smart Movie Ticket Booking Web Server on http://localhost:8080 ...
start "" "http://localhost:8080"
"%JAVA_CMD%" -cp "build;libraries\*" WebServer
pause
