@echo off
REM Builds C:\ScannerAgent-dist with the agent jar + a minimal Java runtime, ready to copy to reception PCs.
REM Run on a Windows build machine with JDK 21 and Maven installed.

cd /d %~dp0..
call mvn -B package -DskipTests || exit /b 1

set DIST=C:\ScannerAgent-dist
rmdir /s /q %DIST% 2>nul
mkdir %DIST%

REM Small bundled Java runtime, so reception PCs do not need Java installed.
REM If the agent fails to start with a missing-module error, add that module to the list below.
jlink --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.net.http,java.security.jgss,java.instrument,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported ^
      --strip-debug --no-header-files --no-man-pages --output %DIST%\runtime || exit /b 1

copy target\scanner-agent-1.0.0.jar %DIST%\
copy install\agent.yml %DIST%\
copy install\ScannerAgent.xml %DIST%\
echo.
echo Done. Add WinSW (renamed to ScannerAgent.exe) and your scanner SDK DLLs to %DIST%,
echo then copy the folder to C:\ScannerAgent on each reception PC.
