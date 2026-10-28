<#
.SYNOPSIS
  Installs the Ulwembu fingerprint scanner program (for the Integrated Biometrics Kojak) on this PC.

.DESCRIPTION
  Run through 1-Install-Scanner-Agent.cmd, which asks Windows for administrator rights.
  As administrator: installs IB's signed USB driver, installs to C:\ScannerAgent and starts
  automatically for every user who signs in. Without administrator rights: installs for the
  current user only and skips the USB driver.

  Exit codes: 0 = installed and scanner connected; 2 = installed but scanner not connected;
  1 = installation failed (nothing is left half-running).

.EXAMPLE
  .\Install-ScannerAgent.ps1
  .\Install-ScannerAgent.ps1 -StationId RECEPTION-02 -NonInteractive -WaitForScannerSeconds 30
#>
param(
    # Recorded with every fingerprint captured on this PC. Defaults to the PC's name.
    [string]$StationId,
    # Exact web addresses of the E-Health app allowed to use the scanner.
    [string[]]$AllowedOrigins = @("https://ehealth.ulwembu.com", "http://ehealth.ulwembu.com:8089", "http://localhost:5173"),
    [string]$InstallDir,
    [int]$Port = 8099,
    # ibscan = the real Kojak; mock = a pretend scanner, for demonstrating without hardware.
    [ValidateSet("ibscan", "mock")]
    [string]$Driver = "ibscan",
    [switch]$SkipDriver,
    # No questions asked (for scripts and AI assistants).
    [switch]$NonInteractive,
    # With -NonInteractive: keep checking for the scanner this many seconds before finishing.
    [int]$WaitForScannerSeconds = 0
)

. (Join-Path $PSScriptRoot "Common.ps1")
$package = Split-Path $PSScriptRoot -Parent
$total = 9
$log = Join-Path $env:TEMP "ulwembu-scanner-install.log"
try { Start-Transcript -Path $log -Force | Out-Null } catch { }

# install-result.json in the package folder: the outcome in a form a script or an AI
# assistant can read, even when the installer ran in a separate administrator window.
function Write-Result([string]$Status, [string]$Message, [bool]$Connected, [string]$Model) {
    $result = [ordered]@{
        status = $Status; message = $Message; scannerConnected = $Connected; deviceModel = $Model
        installDir = $InstallDir; machineWide = [bool](Test-IsAdmin); port = $Port; driver = $Driver
        testPage = "http://127.0.0.1:$Port/"; log = $log; finishedAt = (Get-Date).ToString("s")
    }
    try { $result | ConvertTo-Json | Set-Content -Path (Join-Path $package "install-result.json") -Encoding ASCII } catch { }
}

function Stop-WithError([string]$Message) {
    Write-Result "FAILED" $Message $false $null
    Write-Host ""
    Write-Bad $Message
    Write-Host ""
    Write-Host "INSTALLATION FAILED. Nothing else was changed after this step." -ForegroundColor Red
    Write-Host "Full log: $log"
    try { Stop-Transcript | Out-Null } catch { }
    exit 1
}

Write-Host ""
Write-Host "Ulwembu fingerprint scanner program - installer" -ForegroundColor White
Write-Host "================================================"

# ---------------------------------------------------------------------------------------------
Write-Step 1 $total "Checking this PC"
$admin = Test-IsAdmin
if ($admin) { Write-Ok "Running as administrator (machine-wide install)" }
else { Write-Note "Not running as administrator: installing for this Windows user only, without the USB driver." }

$os = [Environment]::OSVersion.Version
if ($os.Major -lt 10) { Stop-WithError "Windows 10 or 11 is required (this PC reports Windows $os)." }
$arch = $env:PROCESSOR_ARCHITECTURE
if ($env:PROCESSOR_ARCHITEW6432) { $arch = $env:PROCESSOR_ARCHITEW6432 }
if ($arch -eq "ARM64") { Stop-WithError "ARM-based Windows PCs aren't supported: the scanner's USB driver is for Intel/AMD PCs only." }
Write-Ok ("Windows {0}.{1} build {2}, {3}" -f $os.Major, $os.Minor, $os.Build, $arch)
if ($PSVersionTable.PSVersion.Major -lt 5) { Stop-WithError "PowerShell 5.1 or newer is required." }

if (-not $InstallDir) { $InstallDir = Get-DefaultInstallDir $admin }
$drive = Get-PSDrive -Name ($InstallDir.Substring(0, 1)) -ErrorAction SilentlyContinue
if ($drive -and $drive.Free -lt 400MB) { Stop-WithError ("Not enough disk space on {0}: (need 400 MB)." -f $drive.Name) }
Write-Ok "Install folder: $InstallDir"

# ---------------------------------------------------------------------------------------------
Write-Step 2 $total "Checking the package files"
$sums = Join-Path $package "SHA256SUMS.txt"
if (-not (Test-Path $sums)) { Stop-WithError "SHA256SUMS.txt is missing: copy the whole package folder again." }
$checked = 0
foreach ($line in Get-Content $sums) {
    if ($line -notmatch '^([0-9a-f]{64})\s+\*?(.+)$') { continue }
    $expected = $Matches[1]
    $file = Join-Path $package $Matches[2]
    if (-not (Test-Path -LiteralPath $file)) { Stop-WithError "Missing package file: $($Matches[2]). Copy the whole package folder again." }
    $actual = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLower()
    if ($actual -ne $expected) { Stop-WithError "Damaged package file: $($Matches[2]). Copy or unzip the package again." }
    $checked++
}
# Files from a downloaded zip carry Windows' "came from the internet" mark, which can block DLLs.
Get-ChildItem -LiteralPath $package -Recurse -File | Unblock-File -ErrorAction SilentlyContinue
Write-Ok "$checked files present and undamaged"

# ---------------------------------------------------------------------------------------------
Write-Step 3 $total "Stopping any scanner program already running"
$scheduled = Get-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue
if ($scheduled) { Stop-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue }
$running = @(Get-AgentProcesses)
foreach ($process in $running) {
    try {
        Stop-Process -Id $process.ProcessId -Force -ErrorAction Stop
        Write-Ok ("Stopped the previous scanner program (process {0})" -f $process.ProcessId)
    } catch {
        Stop-WithError ("A scanner program started by another Windows user is still running (process {0}). Run this installer as administrator, or sign that user out first." -f $process.ProcessId)
    }
}
Start-Sleep -Seconds 2
$owner = Get-PortOwner $Port
if ($owner) { Stop-WithError ("Port {0} is in use by '{1}' (process {2}). Close that program, or reinstall with -Port and set the same port in the E-Health app." -f $Port, $owner.ProcessName, $owner.Id) }
if ($running.Count -eq 0) { Write-Ok "Nothing was running" }
Write-Ok "Port $Port is free"

# ---------------------------------------------------------------------------------------------
Write-Step 4 $total "Installing the scanner's USB driver (Integrated Biometrics, signed by Microsoft)"
if ($SkipDriver) {
    Write-Note "Skipped (-SkipDriver)."
} elseif (-not $admin) {
    Write-Note "Skipped: installing a driver needs administrator rights. If the scanner isn't found later, run 1-Install-Scanner-Agent.cmd and click Yes when Windows asks for permission."
} else {
    $infFolder = "amd64"
    if ($arch -eq "x86") { $infFolder = "x86" }
    $inf = Join-Path $package "driver\$infFolder\IBScan_Drv.inf"
    $output = & pnputil.exe /add-driver "$inf" /install 2>&1 | Out-String
    $code = $LASTEXITCODE
    # 0 = installed; 259 = added, no matching device plugged in yet; 3010 = restart needed.
    if ($code -eq 0 -or $code -eq 259) {
        Write-Ok "USB driver installed"
        # A scanner plugged in before its driver existed can stay an "unknown device" until replugged.
        if (@(Get-IbUsbDevices | Where-Object { $_.Status -ne "OK" }).Count -gt 0) {
            Write-Note "The scanner is plugged in but Windows hasn't picked up the new driver yet: UNPLUG it now, wait 5 seconds, and plug it back in."
        }
    } elseif ($code -eq 3010) {
        Write-Ok "USB driver installed"
        Write-Note "Windows asks for a restart to finish the driver. Restart the PC after this installer finishes."
    } else {
        Write-Host $output
        Stop-WithError "The USB driver couldn't be installed (pnputil exit code $code)."
    }
}

# ---------------------------------------------------------------------------------------------
Write-Step 5 $total "Copying the scanner program"
$previousStation = $null
$existingConfig = Join-Path $InstallDir "agent.yml"
if (Test-Path $existingConfig) {
    $match = Select-String -Path $existingConfig -Pattern '^\s*station-id:\s*(\S+)' | Select-Object -First 1
    if ($match) { $previousStation = $match.Matches[0].Groups[1].Value }
}
try {
    New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
    foreach ($old in @("jre", "scanner-agent.jar", "start-agent.cmd")) {
        $target = Join-Path $InstallDir $old
        if (Test-Path $target) { Remove-Item -LiteralPath $target -Recurse -Force -Confirm:$false }
    }
    Get-ChildItem -LiteralPath $InstallDir -Filter *.dll -File | Remove-Item -Force -Confirm:$false
    Copy-Item -Path (Join-Path $package "app\*") -Destination $InstallDir -Recurse -Force
    $tools = Join-Path $InstallDir "tools"
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    Copy-Item -Path (Join-Path $PSScriptRoot "*.ps1") -Destination $tools -Force
    Copy-Item -Path (Join-Path $package "2-Test-Scanner.cmd") -Destination (Join-Path $InstallDir "Test-Scanner.cmd") -Force
    $logs = Join-Path $InstallDir "logs"
    New-Item -ItemType Directory -Force -Path $logs | Out-Null
    if ($admin) {
        # Every user who signs in runs the program and writes its log here.
        & icacls.exe "$logs" /grant "*S-1-5-32-545:(OI)(CI)M" /T /Q | Out-Null
    }
} catch {
    Stop-WithError ("Couldn't copy the files to {0}: {1}" -f $InstallDir, $_.Exception.Message)
}
$javaw = Join-Path $InstallDir "jre\bin\javaw.exe"
if (-not (Test-Path $javaw)) { Stop-WithError "The bundled Java runtime is missing after copying." }
Write-Ok "Program, Java runtime and scanner libraries copied to $InstallDir"

# ---------------------------------------------------------------------------------------------
Write-Step 6 $total "Writing this PC's settings"
if (-not $StationId) {
    if ($previousStation) { $StationId = $previousStation } else { $StationId = $env:COMPUTERNAME }
}
$StationId = ($StationId -replace '[^A-Za-z0-9._-]', '-')
$originLines = ($AllowedOrigins | ForEach-Object { "    - $($_.Trim())" }) -join "`r`n"
$config = @"
# Ulwembu fingerprint scanner program - settings for this PC.
# Written by Install-ScannerAgent.ps1 on $(Get-Date -Format "yyyy-MM-dd HH:mm"). Reinstall to change them.
server:
  port: $Port
agent:
  # Recorded with every fingerprint captured on this PC.
  station-id: $StationId
  # The exact web addresses of the E-Health app that may use the scanner.
  allowed-origins:
$originLines
  # ibscan = the Integrated Biometrics Kojak; mock = pretend scanner for demonstrations.
  driver: $Driver
  tray: true
  ibscan:
    spoof-detection: true
    spoof-level: 5
"@
Set-Content -Path $existingConfig -Value $config -Encoding ASCII
Write-Ok "Station name: $StationId"
Write-Ok ("Web app addresses allowed: {0}" -f ($AllowedOrigins -join ", "))
if ($Driver -eq "mock") { Write-Note "Using the PRETEND scanner (-Driver mock): no real fingerprints will be captured." }

# ---------------------------------------------------------------------------------------------
Write-Step 7 $total "Setting it to start automatically when Windows starts"
$arguments = ('-Xmx256m "-Djava.library.path={0}" -jar "{0}\scanner-agent.jar" "--spring.config.additional-location=file:{0}\agent.yml" "--logging.file.name={0}\logs\scanner-agent.log"' -f $InstallDir)
try {
    $action = New-ScheduledTaskAction -Execute $javaw -Argument $arguments -WorkingDirectory $InstallDir
    if ($admin) {
        $trigger = New-ScheduledTaskTrigger -AtLogOn
        $principal = New-ScheduledTaskPrincipal -GroupId "S-1-5-32-545" -RunLevel Limited
    } else {
        $me = [Security.Principal.WindowsIdentity]::GetCurrent().Name
        $trigger = New-ScheduledTaskTrigger -AtLogOn -User $me
        $principal = New-ScheduledTaskPrincipal -UserId $me -LogonType Interactive -RunLevel Limited
    }
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
        -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
    Register-ScheduledTask -TaskName $script:TaskName -Action $action -Trigger $trigger -Principal $principal `
        -Settings $settings -Description "Ulwembu fingerprint scanner program (Integrated Biometrics Kojak)" -Force | Out-Null
    Write-Ok "Starts automatically every time someone signs in to Windows"

    $menu = Get-StartMenuDir $admin
    New-Item -ItemType Directory -Force -Path $menu | Out-Null
    $shell = New-Object -ComObject WScript.Shell
    $shortcut = $shell.CreateShortcut((Join-Path $menu "Start Ulwembu Scanner Agent.lnk"))
    $shortcut.TargetPath = Join-Path $InstallDir "start-agent.cmd"
    $shortcut.WorkingDirectory = $InstallDir
    $shortcut.WindowStyle = 7
    $shortcut.Description = "Start the Ulwembu fingerprint scanner program"
    $shortcut.Save()
    $testShortcut = $shell.CreateShortcut((Join-Path $menu "Test Ulwembu Scanner.lnk"))
    $testShortcut.TargetPath = Join-Path $InstallDir "Test-Scanner.cmd"
    $testShortcut.WorkingDirectory = $InstallDir
    $testShortcut.Save()
    Set-Content -Path (Join-Path $menu "Ulwembu Scanner Test Page.url") -Encoding ASCII `
        -Value "[InternetShortcut]`r`nURL=http://127.0.0.1:$Port/"
    Write-Ok "Start menu: Ulwembu > Start Ulwembu Scanner Agent / Test Ulwembu Scanner / Ulwembu Scanner Test Page"
} catch {
    Stop-WithError ("Couldn't set up automatic start: {0}" -f $_.Exception.Message)
}

# ---------------------------------------------------------------------------------------------
Write-Step 8 $total "Starting the scanner program"
Start-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue
$health = Wait-ForAgent $Port 45
if (-not $health) {
    # Fallback: start it directly for this user.
    Start-Process -FilePath (Join-Path $InstallDir "start-agent.cmd") -WorkingDirectory $InstallDir -WindowStyle Hidden
    $health = Wait-ForAgent $Port 45
}
if (-not $health) {
    $agentLog = Join-Path $InstallDir "logs\scanner-agent.log"
    if (Test-Path $agentLog) { Get-Content $agentLog -Tail 25 | ForEach-Object { Write-Host "    $_" } }
    Stop-WithError "The scanner program didn't start. See the lines above and $agentLog"
}
Write-Ok ("Scanner program {0} is running on http://127.0.0.1:{1}/" -f $health.agentVersion, $Port)
if ($health.problem -and $health.problem -match "couldn't be loaded") {
    Stop-WithError ("The scanner program started but can't load the Integrated Biometrics libraries: {0}" -f $health.problem)
}
Write-Ok "Integrated Biometrics scanner libraries loaded"

# ---------------------------------------------------------------------------------------------
Write-Step 9 $total "Checking for the fingerprint scanner"
if ($NonInteractive) {
    $health = Wait-ForScannerQuietly $Port $WaitForScannerSeconds
    Show-ScannerBanner $health
} else {
    $health = Wait-ForScannerInteractive $Port
}
$connected = [bool]($health -and $health.deviceConnected)
$model = $null
if ($connected) { $model = $health.deviceModel }
$advice = $null
if (-not $connected) { $advice = Get-ScannerAdvice $health }
Write-Result "INSTALLED" $advice $connected $model

Write-Host ""
Write-Host "SUCCESS: SCANNER PROGRAM INSTALLED AND RUNNING." -ForegroundColor Green
if ($connected) {
    Write-Host ("SCANNER STATUS: CONNECTED - {0}" -f $health.deviceModel) -ForegroundColor Green
} else {
    Write-Host ("SCANNER STATUS: NOT CONNECTED - {0}" -f $advice) -ForegroundColor Yellow
    Write-Host "  The program keeps watching: a Windows notification appears the moment the scanner is plugged in."
}
Write-Host ("Installed to:  {0}" -f $InstallDir)
Write-Host ("Test page:     http://127.0.0.1:{0}/" -f $Port)
Write-Host ("Next step:     run 2-Test-Scanner.cmd (see HOW-TO-TEST.md)")
Write-Host ("Install log:   {0}" -f $log)

if (-not $NonInteractive) {
    $open = Read-Host "Open the scanner test page in the browser now? [Y/n]"
    if ($open -notmatch '^\s*[nN]') { Start-Process ("http://127.0.0.1:{0}/" -f $Port) }
}
try { Stop-Transcript | Out-Null } catch { }
if ($connected) { exit 0 } else { exit 2 }
