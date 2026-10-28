<#
.SYNOPSIS
  Removes the Ulwembu fingerprint scanner program from this PC.

.DESCRIPTION
  Stops the program, removes its automatic start and Start menu entries, and deletes its
  folder. The scanner's USB driver is left in place unless -RemoveDriver is given (it does
  no harm, and other scanner software may use it).
#>
param(
    [string]$InstallDir,
    [switch]$RemoveDriver,
    [switch]$NonInteractive
)

. (Join-Path $PSScriptRoot "Common.ps1")
$admin = Test-IsAdmin
if (-not $InstallDir) { $InstallDir = Find-InstallDir }

Write-Host ""
Write-Host "Ulwembu fingerprint scanner program - uninstall" -ForegroundColor White
Write-Host "================================================"
if (-not $NonInteractive) {
    $answer = Read-Host "Remove the scanner program from this PC? [y/N]"
    if ($answer -notmatch '^\s*[yY]') { Write-Host "Nothing was changed."; exit 0 }
}

$task = Get-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue
if ($task) {
    Stop-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue
    try {
        Unregister-ScheduledTask -TaskName $script:TaskName -Confirm:$false
        Write-Ok "Automatic start removed"
    } catch {
        Write-Bad "Couldn't remove the automatic start (installed by an administrator?): run 3-Uninstall-Scanner-Agent.cmd and click Yes."
        exit 1
    }
}
foreach ($process in @(Get-AgentProcesses)) {
    Stop-Process -Id $process.ProcessId -Force -ErrorAction SilentlyContinue
    Write-Ok ("Stopped the scanner program (process {0})" -f $process.ProcessId)
}
Start-Sleep -Seconds 2
foreach ($machine in @($true, $false)) {
    $menu = Get-StartMenuDir $machine
    if (Test-Path $menu) { Remove-Item -LiteralPath $menu -Recurse -Force -Confirm:$false -ErrorAction SilentlyContinue }
}
Write-Ok "Start menu entries removed"
if ($InstallDir -and (Test-Path $InstallDir)) {
    try {
        Remove-Item -LiteralPath $InstallDir -Recurse -Force -Confirm:$false
        Write-Ok "Removed $InstallDir"
    } catch {
        Write-Bad ("Couldn't delete {0}: {1}" -f $InstallDir, $_.Exception.Message)
        exit 1
    }
}

if ($RemoveDriver) {
    if (-not $admin) {
        Write-Note "Removing the USB driver needs administrator rights; it was left in place."
    } else {
        $published = $null
        $current = $null
        foreach ($line in (& pnputil.exe /enum-drivers)) {
            if ($line -match '^\s*Published Name\s*:\s*(\S+)') { $current = $Matches[1] }
            if ($line -match '^\s*Original Name\s*:\s*ibscan_drv\.inf') { $published = $current }
        }
        if ($published) {
            & pnputil.exe /delete-driver $published /uninstall /force | Out-Null
            Write-Ok "USB driver removed ($published)"
        } else {
            Write-Ok "No Integrated Biometrics USB driver to remove"
        }
    }
}

Write-Host ""
Write-Host "UNINSTALLED: the scanner program has been removed from this PC." -ForegroundColor Green
exit 0
