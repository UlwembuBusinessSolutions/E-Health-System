@echo off
rem ======================================================================
rem  Remove the Ulwembu fingerprint scanner program from this PC.
rem  Double-click this file and click YES when Windows asks for permission.
rem  Add -RemoveDriver to also remove the scanner's USB driver.
rem ======================================================================
setlocal
cd /d "%~dp0"
set "ARGS=%*"
if /i "%~1"=="--elevated" set "ARGS="
net session >nul 2>&1
if errorlevel 1 (
  if /i "%~1"=="--elevated" goto run
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList '--elevated' -Verb RunAs" 2>nul
  if errorlevel 1 goto run
  exit /b 0
)
:run
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\Uninstall-ScannerAgent.ps1" %ARGS%
set "CODE=%ERRORLEVEL%"
echo %ARGS% | find /i "-NonInteractive" >nul || pause
exit /b %CODE%
