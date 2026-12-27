@echo off
rem First-time server setup. See README.md
setlocal
cd /d "%~dp0"

echo [1/3] Building the plugin...
call "%~dp0gradlew.bat" deploy --console=plain
if errorlevel 1 goto fail

echo [2/3] Copying BetterModel and models...
if not exist "server\plugins\BetterModel\models" mkdir "server\plugins\BetterModel\models"
copy /y "plugin\libs\bettermodel-3.8.0-paper.jar" "server\plugins\" >nul || goto fail
rem BetterModel numbers models by the whole set, so its two default models must be here too.
rem Without them the ids do not match pack.zip and models look wrong.
"%SystemRoot%\System32\tar.exe" -xf "plugin\libs\bettermodel-3.8.0-paper.jar" -C "server\plugins\BetterModel\models" blue_wizard.bbmodel demon_knight.bbmodel || goto fail
copy /y "models\fx\*.bbmodel" "server\plugins\BetterModel\models\" >nul || goto fail
copy /y "models\boss\*.bbmodel" "server\plugins\BetterModel\models\" >nul || goto fail
copy /y "models\armor\*.bbmodel" "server\plugins\BetterModel\models\" >nul || goto fail

echo [3/3] Server settings...
if exist "server\server.properties" (
    echo   server.properties already exists, keeping it.
) else (
    copy "server\server.properties.example" "server\server.properties" >nul || goto fail
)

echo.
echo Setup finished.
if not exist "server\paper.jar" echo NEXT: put the Paper 26.3 jar at server\paper.jar
if not defined NO_PAUSE pause
exit /b 0

:fail
echo.
echo SETUP FAILED - see the message above.
if not defined NO_PAUSE pause
exit /b 1
