@echo off
rem Starts the Ulwembu fingerprint scanner agent from the folder this script is in,
rem with no console window. Expects next to it: scanner-agent.jar, agent.yml, the
rem Integrated Biometrics DLLs, and a jre\ folder matching those DLLs (32-bit for IB's
rem 32-bit SDK). build-dist.ps1 assembles exactly that folder.
rem
rem The working directory and PATH both point here because IBScanUltimateJNI.dll loads
rem IBScanUltimate.dll and ACamSDK.dll by name, and Windows only finds them on its
rem normal DLL search path.
cd /d "%~dp0"
set "PATH=%~dp0;%PATH%"
start "" "%~dp0jre\bin\javaw.exe" -Xmx256m "-Djava.library.path=%~dp0." -jar "%~dp0scanner-agent.jar" "--spring.config.additional-location=file:%~dp0agent.yml" "--logging.file.name=%~dp0logs\scanner-agent.log"
