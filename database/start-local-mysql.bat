@echo off
cd /d "%~dp0"
set "MYSQL_BIN=C:\Program Files\MySQL\MySQL Server 8.0\bin"
if not exist "%MYSQL_BIN%\mysqld.exe" (
    echo [ERROR] MySQL Server 8.0 not found at "%MYSQL_BIN%".
    pause
    exit /b 1
)
echo Starting local MySQL Server 8.0 on port 3306...
start "MySQL80-SmartMovie" /min "%MYSQL_BIN%\mysqld.exe" --datadir="%~dp0mysql_data" --port=3306 --console
timeout /t 3 /nobreak >nul
echo MySQL started! Keep this minimized or run stop-local-mysql.bat when finished.
