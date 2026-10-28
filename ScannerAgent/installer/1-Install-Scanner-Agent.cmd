@echo off
rem ======================================================================
rem  STEP 1: Install the Ulwembu fingerprint scanner program.
rem  Double-click this file. When Windows asks "Do you want to allow this
rem  app to make changes to your device?", click YES.
rem
rem  Options (from an administrator Command Prompt):
rem    1-Install-Scanner-Agent.cmd -StationId RECEPTION-02
rem    1-Install-Scanner-Agent.cmd -NonInteractive -WaitForScannerSeconds 30
rem ======================================================================
setlocal
cd /d "%~dp0"
set "ARGS=%*"
if /i "%~1"=="--elevated" set "ARGS="

rem Administrator rights are needed for the scanner's USB driver and C:\ScannerAgent.
net session >nul 2>&1
if errorlevel 1 (
  if /i "%~1"=="--elevated" goto run
  echo Asking Windows for administrator permission - click YES on the prompt...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList '--elevated' -Verb RunAs" 2>nul
  if errorlevel 1 (
    echo.
    echo Administrator permission was refused. Installing for this Windows user only,
    echo without the scanner's USB driver.
    echo.
    goto run
  )
  exit /b 0
)

:run
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\Install-ScannerAgent.ps1" %ARGS%
set "CODE=%ERRORLEVEL%"
echo %ARGS% | find /i "-NonInteractive" >nul || pause
exit /b %CODE%
