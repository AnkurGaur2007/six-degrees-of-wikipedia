@echo off
rem Six Degrees of Wikipedia - one-click launcher.
rem Double-click this file: it builds on the first run, serves the UI and opens http://127.0.0.1:8080/
rem   start.bat                        serves data\simplewiki.graph when present, else data\mini.graph
rem   start.bat data\synth-250k.sixd   serves a specific graph
rem Set SIXDEGREES_NO_BROWSER=1 to start without opening a browser.
setlocal EnableExtensions
title Six Degrees of Wikipedia
cd /d "%~dp0"
chcp 65001 >nul

set "PORT=8080"
set "URL=http://127.0.0.1:%PORT%/"

where java >nul 2>nul
if errorlevel 1 (
  echo [X] Java was not found on PATH.
  echo     Install Java 21 or newer from https://adoptium.net/
  echo     If Java is already installed, put its bin folder on PATH or set JAVA_HOME.
  echo.
  pause
  exit /b 1
)

rem Rebuild when the jar is missing or older than the code, so the page never
rem serves an older UI than the files in this folder.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\needs-build.ps1"
set "NEEDS_BUILD=%ERRORLEVEL%"

rem Already serving? Then only open the page, but say so when that server is stale.
powershell -NoProfile -Command "try { $w = New-Object Net.WebClient; $w.Proxy = $null; $s = $w.DownloadString('%URL%api/info'); if ($s -notmatch 'ok') { exit 1 }; exit 0 } catch { exit 1 }"
if not errorlevel 1 (
  if "%NEEDS_BUILD%"=="1" (
    echo A server is already running at %URL% with an older build.
    echo Stop it ^(Ctrl+C in its window^) and run start.bat again to load the new UI.
    echo.
    pause
    exit /b 1
  )
  echo Already running at %URL%.
  if not defined SIXDEGREES_NO_BROWSER start "" "%URL%"
  exit /b 0
)

if "%NEEDS_BUILD%"=="1" (
  echo Building target\sixdegrees.jar - this takes about a minute.
  echo.
  call "%~dp0mvnw.cmd" -q -B package
  if errorlevel 1 (
    echo.
    echo [X] Build failed. The Maven output above says why.
    pause
    exit /b 1
  )
)

if not defined SIXDEGREES_NO_BROWSER (
  start "" powershell -NoProfile -WindowStyle Hidden -Command "for ($i = 0; $i -lt 240; $i++) { try { $w = New-Object Net.WebClient; $w.Proxy = $null; $w.DownloadString('%URL%api/info') | Out-Null; Start-Process '%URL%'; exit } catch { Start-Sleep -Milliseconds 500 } }"
)

echo Starting the server. The page opens by itself when the graph is loaded.
echo Press Ctrl+C to stop.
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run.ps1" %*
set "CODE=%ERRORLEVEL%"
if not "%CODE%"=="0" (
  echo.
  echo Server stopped with exit code %CODE%.
  pause
)
exit /b %CODE%
