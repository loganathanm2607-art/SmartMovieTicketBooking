@echo off
setlocal enabledelayedexpansion

cd /d "%~dp0"

set "JAVAC_CMD=javac"
where javac >nul 2>&1
if errorlevel 1 (
    for /d %%D in ("%LOCALAPPDATA%\Programs\EclipseAdoptium\jdk-*") do (
        if exist "%%D\bin\javac.exe" set "JAVAC_CMD=%%D\bin\javac.exe"
    )
)

echo Using compiler: "%JAVAC_CMD%"
if not exist "build" mkdir "build"

"%JAVAC_CMD%" -encoding UTF-8 -cp "libraries\*" -d build src\*.java
if errorlevel 1 (
    echo.
    echo [ERROR] Compilation failed! Check the errors above.
    pause
    exit /b 1
)

echo.
echo [SUCCESS] Compiled all Java classes into build\
pause
