@echo off
set "MYSQL_BIN=C:\Program Files\MySQL\MySQL Server 8.0\bin"
echo Stopping local MySQL Server 8.0...
"%MYSQL_BIN%\mysqladmin.exe" -u root -P 3306 shutdown
if errorlevel 1 (
    echo Note: If your root user has a password, pass -p to mysqladmin.
) else (
    echo MySQL Server stopped cleanly.
)
pause
