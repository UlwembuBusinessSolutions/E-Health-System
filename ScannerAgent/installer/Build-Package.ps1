# Builds the hand-over installer package for a scanner PC:
#   deploy\ulwembu-scanner-agent-<version>\   and   deploy\ulwembu-scanner-agent-<version>.zip
# from target\scanner-agent.jar (run "mvn -DskipTests package" first), a 32-bit Java 17 runtime,
# the IB SDK (DLLs + signed USB driver), and the scripts/docs in this folder.
param(
    [Parameter(Mandatory = $true)]
    [string]$Jre,
    [string]$Version = "1.1.0",
    [string]$Sdk = (Join-Path $PSScriptRoot "..\..\Docs\fingerprint-system\IBScanUltimateSDK"),
    [string]$OutRoot = (Join-Path $PSScriptRoot "..\..\deploy")
)
$ErrorActionPreference = "Stop"
$agent = Split-Path $PSScriptRoot -Parent
$name = "ulwembu-scanner-agent-$Version"
$pkg = Join-Path (Resolve-Path $OutRoot) $name

# app\: jar + DLLs + JRE, with build-dist.ps1's 32/64-bit check.
& (Join-Path $agent "install\build-dist.ps1") -Jre $Jre -Sdk $Sdk | Out-Null
$dist = Join-Path $agent "target\ScannerAgent-dist"
if (Test-Path $pkg) { Remove-Item $pkg -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory -Force (Join-Path $pkg "app"), (Join-Path $pkg "scripts") | Out-Null
Copy-Item (Join-Path $dist "*") (Join-Path $pkg "app") -Recurse -Exclude logs

# driver\: only the signed INF + catalog (+ co-installers); IB's unsigned setup programs are left out.
foreach ($arch in @("amd64", "x86")) {
    New-Item -ItemType Directory -Force (Join-Path $pkg "driver\$arch") | Out-Null
    Copy-Item (Join-Path $Sdk "Driver\$arch\*") (Join-Path $pkg "driver\$arch") -Exclude dpinst.exe
}

Copy-Item (Join-Path $PSScriptRoot "*.cmd"), (Join-Path $PSScriptRoot "*.md") $pkg
Copy-Item (Join-Path $PSScriptRoot "scripts\*.ps1") (Join-Path $pkg "scripts")

$jar = (Get-FileHash (Join-Path $pkg "app\scanner-agent.jar") -Algorithm SHA256).Hash.ToLower()
$runtime = (Get-Content (Join-Path $pkg "app\jre\release") | Where-Object { $_ -match '^JAVA_RUNTIME_VERSION=' }) -replace '"', ''
[ordered]@{
    package = "ulwembu-scanner-agent"; version = $Version; builtAt = (Get-Date).ToString("s")
    scanner = "Integrated Biometrics Kojak (KJ210DA-E00); USB VID_113F PID 1300/1301/1A00/1F00"
    supports = "Windows 10/11, Intel/AMD (x64 or x86). Not ARM."
    components = [ordered]@{
        "app/scanner-agent.jar" = "Ulwembu scanner agent (Spring Boot 3.3.4, Java 17); sha256 $jar"
        "app/jre" = "Eclipse Temurin 17 JRE, Windows x86 32-bit ($runtime)"
        "app/*.dll" = "Integrated Biometrics IBScanUltimate SDK runtime + NFIQ2 plugin (32-bit)"
        "driver/" = "Integrated Biometrics USB driver (WinUSB), catalog signed by Microsoft"
    }
    entryPoints = [ordered]@{ install = "1-Install-Scanner-Agent.cmd"; test = "2-Test-Scanner.cmd"; uninstall = "3-Uninstall-Scanner-Agent.cmd" }
    docs = @("START-HERE.md", "AI-INSTALL-GUIDE.md", "HOW-TO-TEST.md")
} | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $pkg "package-manifest.json") -Encoding ASCII

# SHA256SUMS.txt: the installer refuses to run if any file is missing or changed.
$lines = foreach ($f in Get-ChildItem $pkg -Recurse -File) {
    "{0}  {1}" -f (Get-FileHash $f.FullName -Algorithm SHA256).Hash.ToLower(), $f.FullName.Substring($pkg.Length + 1)
}
Set-Content (Join-Path $pkg "SHA256SUMS.txt") $lines -Encoding ASCII

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = "$pkg.zip"
if (Test-Path $zip) { Remove-Item $zip -Force -Confirm:$false }
[System.IO.Compression.ZipFile]::CreateFromDirectory($pkg, $zip, [System.IO.Compression.CompressionLevel]::Optimal, $true)
Write-Host ("Built {0} ({1} files) and {2} ({3:N1} MB)" -f $pkg, $lines.Count, $zip, ((Get-Item $zip).Length / 1MB))
