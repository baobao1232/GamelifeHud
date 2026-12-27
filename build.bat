@echo off
setlocal EnableExtensions

echo ========================================
echo   Building GamelifeHUD
echo ========================================
echo.

set "TARGET_DIR=hudengine-plugin\target"
set "DEST_DIR=C:\Users\Admin\Desktop\build-code\plugins"
set "DEST_JAR=%DEST_DIR%\GamelifeHUD.jar"
set "SOURCE_JAR="

echo [INFO] Cleaning and building...
echo.

call mvnw.cmd -pl hudengine-plugin -am clean package -DskipTests

if errorlevel 1 (
    echo.
    echo [ERROR] Build failed! JAR not copied.
    pause
    exit /b 1
)

REM Find the actual GamelifeHUD artifact, excluding original- backups
for %%F in ("%TARGET_DIR%\GamelifeHUD-*.jar") do (
    if exist "%%~fF" (
        set "SOURCE_JAR=%%~fF"
    )
)

if not defined SOURCE_JAR (
    echo.
    echo [ERROR] GamelifeHUD JAR not found!
    echo.
    echo [INFO] Available JAR files:
    dir /b "%TARGET_DIR%\*.jar" 2>nul
    pause
    exit /b 1
)

if not exist "%DEST_DIR%" mkdir "%DEST_DIR%"

echo.
echo [INFO] Source JAR:
echo %SOURCE_JAR%
echo.
echo [INFO] Copying as GamelifeHUD.jar...

copy /Y "%SOURCE_JAR%" "%DEST_JAR%" >nul

if errorlevel 1 (
    echo [ERROR] Copy failed!
    pause
    exit /b 1
)

echo.
echo ========================================
echo   [SUCCESS] Build and copy completed!
echo ========================================
echo Source:      %SOURCE_JAR%
echo Destination: %DEST_JAR%
echo.

pause
endlocal