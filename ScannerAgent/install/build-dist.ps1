# Assembles the folder that gets copied to each scanner PC (C:\ScannerAgent):
#   scanner-agent.jar, agent.yml, start-agent.cmd, the IB SDK DLLs, and jre\.
# Run after "mvn package" in ScannerAgent\. Refuses to build a folder whose Java
# runtime and SDK DLLs are different bitness, the one mistake that makes the
# agent report "SDK couldn't be loaded" on every PC.
param(
    [Parameter(Mandatory = $true)]
    [string]$Jre,
    [string]$Sdk = (Join-Path $PSScriptRoot "..\..\Docs\fingerprint-system\IBScanUltimateSDK"),
    [string]$Out = (Join-Path $PSScriptRoot "..\target\ScannerAgent-dist")
)
$ErrorActionPreference = "Stop"

function Get-PeMachine([string]$path) {
    $bytes = [System.IO.File]::ReadAllBytes($path)
    $peOffset = [BitConverter]::ToInt32($bytes, 0x3C)
    switch ([BitConverter]::ToUInt16($bytes, $peOffset + 4)) {
        0x014c { return "32-bit" }
        0x8664 { return "64-bit" }
        default { return "unknown" }
    }
}

$jar = Join-Path $PSScriptRoot "..\target\scanner-agent.jar"
if (-not (Test-Path $jar)) { throw "Build the agent first: mvn -DskipTests package (in ScannerAgent\)" }
$sdkLib = Join-Path $Sdk "Lib"
if (-not (Test-Path (Join-Path $sdkLib "IBScanUltimateJNI.dll"))) { throw "IBScanUltimate SDK not found under $Sdk" }
if (-not (Test-Path (Join-Path $Jre "bin\javaw.exe"))) { throw "No Java runtime at $Jre (expected bin\javaw.exe)" }

$sdkBits = Get-PeMachine (Join-Path $sdkLib "IBScanUltimateJNI.dll")
$jreBits = Get-PeMachine (Join-Path $Jre "bin\java.dll")
if ($sdkBits -ne $jreBits) {
    throw "The SDK DLLs are $sdkBits but the Java runtime is $jreBits. Use a $sdkBits Java 17 runtime."
}

if (Test-Path $Out) { Remove-Item -Recurse -Force $Out -Confirm:$false }
New-Item -ItemType Directory -Force (Join-Path $Out "logs") | Out-Null
Copy-Item $jar $Out
Copy-Item (Join-Path $PSScriptRoot "agent.yml") $Out
Copy-Item (Join-Path $PSScriptRoot "start-agent.cmd") $Out
Copy-Item (Join-Path $sdkLib "*.dll") $Out
Copy-Item -Recurse $Jre (Join-Path $Out "jre")

Write-Host "Built $Out ($sdkBits SDK + $jreBits Java)."
Write-Host "Copy it to C:\ScannerAgent on each scanner PC, set station-id in agent.yml, then see README.md."
