# Shared by Install-, Test- and Uninstall-ScannerAgent.ps1. Windows PowerShell 5.1
# compatible (no ternaries, no &&), because that is what every Windows 10/11 PC has.

$ErrorActionPreference = "Stop"
Set-StrictMode -Version 2.0

$script:TaskName = "Ulwembu Scanner Agent"
$script:DefaultPort = 8099
$script:IbVendorId = "VID_113F"   # Integrated Biometrics USB vendor id (Kojak = PID 1300/1301/1A00/1F00)

# Calls to 127.0.0.1 must never go through a corporate proxy.
[System.Net.WebRequest]::DefaultWebProxy = New-Object System.Net.WebProxy

function Write-Step([int]$Number, [int]$Total, [string]$Text) {
    Write-Host ""
    Write-Host ("[{0}/{1}] {2}" -f $Number, $Total, $Text) -ForegroundColor Cyan
}
function Write-Ok([string]$Text) { Write-Host "  OK    $Text" -ForegroundColor Green }
function Write-Note([string]$Text) { Write-Host "  NOTE  $Text" -ForegroundColor Yellow }
function Write-Bad([string]$Text) { Write-Host "  FAIL  $Text" -ForegroundColor Red }

function Test-IsAdmin {
    $principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

# Where an install lives: machine-wide when installed as administrator, per user otherwise.
function Get-DefaultInstallDir([bool]$Machine) {
    if ($Machine) { return "C:\ScannerAgent" }
    return (Join-Path $env:LOCALAPPDATA "Ulwembu\ScannerAgent")
}

function Get-StartMenuDir([bool]$Machine) {
    if ($Machine) { return (Join-Path $env:ProgramData "Microsoft\Windows\Start Menu\Programs\Ulwembu") }
    return (Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs\Ulwembu")
}

# The install folder actually present on this PC (machine-wide first), or $null.
function Find-InstallDir {
    foreach ($dir in @((Get-DefaultInstallDir $true), (Get-DefaultInstallDir $false))) {
        if (Test-Path (Join-Path $dir "scanner-agent.jar")) { return $dir }
    }
    return $null
}

function Get-AgentHealth([int]$Port) {
    try {
        return Invoke-RestMethod -Uri ("http://127.0.0.1:{0}/v1/health" -f $Port) -TimeoutSec 5 -UseBasicParsing
    } catch {
        return $null
    }
}

function Wait-ForAgent([int]$Port, [int]$Seconds) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        $health = Get-AgentHealth $Port
        if ($health) { return $health }
        Start-Sleep -Seconds 1
    }
    return $null
}

function Get-AgentProcesses {
    Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine -match 'scanner-agent\.jar' }
}

function Get-PortOwner([int]$Port) {
    $listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $listener) { return $null }
    return Get-Process -Id $listener.OwningProcess -ErrorAction SilentlyContinue
}

# Integrated Biometrics devices Windows can see on USB, whether or not the SDK can use them.
function Get-IbUsbDevices {
    Get-PnpDevice -PresentOnly -ErrorAction SilentlyContinue |
        Where-Object { $_.InstanceId -match $script:IbVendorId }
}

function Get-ScannerAdvice($Health) {
    $usb = @(Get-IbUsbDevices)
    if ($usb.Count -eq 0) {
        return "Windows can't see an Integrated Biometrics scanner on USB. Plug the Kojak in (try another USB port or cable)."
    }
    $bad = @($usb | Where-Object { $_.Status -ne "OK" })
    if ($bad.Count -gt 0) {
        return ("Windows sees the scanner ({0}) but its driver isn't working (status: {1}). Run the installer as administrator so it can install the USB driver, then unplug and replug the scanner." -f $bad[0].FriendlyName, $bad[0].Status)
    }
    if ($Health -and $Health.problem) { return $Health.problem }
    return "Windows sees the scanner. Wait 10 seconds for it to finish starting, then check again."
}

function Show-ScannerBanner($Health) {
    Write-Host ""
    if ($Health -and $Health.deviceConnected) {
        Write-Host "  ==============================================================" -ForegroundColor Green
        Write-Host "    SCANNER CONNECTED" -ForegroundColor Green
        Write-Host ("    {0}" -f $Health.deviceModel) -ForegroundColor Green
        Write-Host "  ==============================================================" -ForegroundColor Green
    } else {
        Write-Host "  ==============================================================" -ForegroundColor Red
        Write-Host "    SCANNER NOT CONNECTED" -ForegroundColor Red
        Write-Host ("    {0}" -f (Get-ScannerAdvice $Health)) -ForegroundColor Red
        Write-Host "  ==============================================================" -ForegroundColor Red
    }
}

# Asks until the scanner shows up or the person chooses to skip. Returns the last health.
function Wait-ForScannerInteractive([int]$Port) {
    $health = Get-AgentHealth $Port
    while (-not ($health -and $health.deviceConnected)) {
        Show-ScannerBanner $health
        Write-Host ""
        $answer = Read-Host "  Plug the scanner in, wait 10 seconds, then press ENTER to check again (or type S then ENTER to skip)"
        if ($answer -match '^\s*[sS]') { break }
        $health = Get-AgentHealth $Port
    }
    Show-ScannerBanner $health
    return $health
}

function Wait-ForScannerQuietly([int]$Port, [int]$Seconds) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    do {
        $health = Get-AgentHealth $Port
        if ($health -and $health.deviceConnected) { return $health }
        if ($Seconds -gt 0) { Start-Sleep -Seconds 2 }
    } while ((Get-Date) -lt $deadline)
    return $health
}
