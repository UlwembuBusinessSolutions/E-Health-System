@echo off
rem ======================================================================
rem  STEP 2: Test the fingerprint scanner program.
rem  Double-click this file. It checks everything step by step (PASS/FAIL),
rem  tells you whether the scanner is connected, then opens the test page.
rem
rem  Options:
rem    2-Test-Scanner.cmd -Capture      also capture both thumbs for real
rem    2-Test-Scanner.cmd -SelfTest     also test a capture with a pretend scanner
rem    2-Test-Scanner.cmd -SelfTest -NonInteractive -NoBrowser   (for an AI assistant)
rem ======================================================================
setlocal
cd /d "%~dp0"
set "TOOLS=%~dp0scripts"
if not exist "%TOOLS%\Test-ScannerAgent.ps1" set "TOOLS=%~dp0tools"
powershell -NoProfile -ExecutionPolicy Bypass -File "%TOOLS%\Test-ScannerAgent.ps1" %*
set "CODE=%ERRORLEVEL%"
echo %* | find /i "-NonInteractive" >nul || pause
exit /b %CODE%
