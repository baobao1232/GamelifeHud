@echo off
cd /d "%~dp0"
call mvnw.cmd --batch-mode --no-transfer-progress clean package
exit /b %errorlevel%
