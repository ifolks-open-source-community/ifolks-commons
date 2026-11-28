@echo off
set "NEW_VERSION=%~1"
if "%NEW_VERSION%"=="" set /p "NEW_VERSION=Enter new version [e.g. 1.2.0 or 1.3.0-SNAPSHOT]: "

if "%NEW_VERSION%"=="" (
    echo No version entered. Aborting.
    if "%~1"=="" pause
    exit /b 1
)

echo.
echo ========================================================
echo Updating Maven POMs across all modules to %NEW_VERSION%...
echo ========================================================
call mvn versions:set -DnewVersion=%NEW_VERSION% -DgenerateBackupPoms=false

if /i "%NEW_VERSION:~-9%"=="-SNAPSHOT" (
    echo.
    echo Skipping README.md update for SNAPSHOT version ^(%NEW_VERSION%^).
) else (
    echo.
    echo ========================================================
    echo Updating README.md with release version %NEW_VERSION%...
    echo ========================================================
    powershell -NoProfile -Command "$utf8 = New-Object System.Text.UTF8Encoding($false); $path = (Resolve-Path 'README.md').Path; $content = [System.IO.File]::ReadAllText($path, $utf8); $updated = [regex]::Replace($content, '(<groupId>org\.ifolks\.commons</groupId>\s*<artifactId>[^<]+</artifactId>\s*<version>)[^<]+(</version>)', '${1}%NEW_VERSION%${2}'); [System.IO.File]::WriteAllText($path, $updated, $utf8)"
)

echo.
echo ========================================================
echo Version successfully updated to %NEW_VERSION%!
echo ========================================================
if "%~1"=="" pause
