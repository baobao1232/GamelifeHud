@echo off
setlocal EnableExtensions
cd /d "%~dp0"
set "DIALOG=%~dp0..\dialog-engine"

where java >nul 2>&1
if errorlevel 1 (
  echo [ERROR] Java 21 or newer is required.
  exit /b 1
)
if not exist "%DIALOG%\gradlew.bat" (
  echo [INFO] Forked Dialog Engine not found alongside GamelifeHud.
  where git >nul 2>&1
  if errorlevel 1 (
    echo [ERROR] Install Git or clone https://github.com/baobao1232/dialog-engine
    exit /b 1
  )
  git clone https://github.com/baobao1232/dialog-engine.git "%DIALOG%"
  if errorlevel 1 exit /b 1
)
echo [1/3] Building the forked Dialog Engine runtime...
pushd "%DIALOG%"
call gradlew.bat --no-daemon shadowJar
if errorlevel 1 (
  popd
  exit /b 1
)
popd
if not exist "%DIALOG%\build\libs\dialog-engine-0.9.1.jar" (
  echo [ERROR] Missing built Dialog Engine jar.
  exit /b 1
)
echo [2/3] Installing the shaded runtime into local Maven cache...
call mvnw.cmd --batch-mode --no-transfer-progress org.apache.maven.plugins:maven-install-plugin:3.1.2:install-file -Dfile="%DIALOG%\build\libs\dialog-engine-0.9.1.jar" -DgroupId=ai.resourcepack -DartifactId=dialog-engine-embedded -Dversion=0.9.1 -Dpackaging=jar
if errorlevel 1 exit /b 1
echo [3/3] Building ONE GameLifeHUD plugin jar...
call mvnw.cmd --batch-mode --no-transfer-progress clean package
if errorlevel 1 exit /b 1
echo.
echo [SUCCESS] hudengine-plugin\target\GamelifeHUD-1.0.0-SNAPSHOT.jar
echo Only this ONE jar goes in your server's plugins folder.
endlocal
