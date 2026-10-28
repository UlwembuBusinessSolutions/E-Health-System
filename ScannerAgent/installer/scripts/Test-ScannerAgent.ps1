<#
.SYNOPSIS
  Checks the installed Ulwembu fingerprint scanner program, step by step.

.DESCRIPTION
  Every check prints PASS or FAIL with what to do about a failure.
    (no switches)   Checks the install and whether the scanner is connected, then opens the test page.
    -SelfTest       Also proves the program can capture, using a pretend scanner on port 8098.
                    Needs no scanner and no person: safe for an AI assistant to run.
    -Capture        Also does a real capture: someone puts both thumbs on the scanner.
  Exit code 0 = every check passed, 1 = at least one failed.

.EXAMPLE
  .\Test-ScannerAgent.ps1 -SelfTest -NonInteractive -NoBrowser
  .\Test-ScannerAgent.ps1 -Capture
#>
param(
    [string]$InstallDir,
    [int]$Port = 8099,
    [switch]$SelfTest,
    [switch]$Capture,
    [switch]$NoBrowser,
    [switch]$NonInteractive
)

. (Join-Path $PSScriptRoot "Common.ps1")
$script:failures = 0
# .NET tasks wrap the real reason ("connection refused") in "One or more errors occurred".
function Get-Reason($ErrorRecord) {
    $e = $ErrorRecord.Exception
    while ($e.InnerException) { $e = $e.InnerException }
    return $e.Message
}
function Pass([string]$Text) { Write-Host "  PASS  $Text" -ForegroundColor Green }
function Fail([string]$Text, [string]$Fix) {
    Write-Host "  FAIL  $Text" -ForegroundColor Red
    if ($Fix) { Write-Host "        What to do: $Fix" -ForegroundColor Yellow }
    $script:failures++
}

# One capture over the program's WebSocket, the same messages the E-Health app sends.
# Returns the fingers found ({position, nfiq2, liveness, width, height}) or throws.
function Invoke-AgentCapture([int]$AgentPort, [string]$StartJson, [int]$TimeoutSeconds) {
    $socket = New-Object System.Net.WebSockets.ClientWebSocket
    try { $socket.Options.SetRequestHeader("Origin", "http://127.0.0.1:$AgentPort") } catch { }
    $cts = New-Object System.Threading.CancellationTokenSource ([TimeSpan]::FromSeconds($TimeoutSeconds + 15))
    $socket.ConnectAsync([Uri]"ws://127.0.0.1:$AgentPort/v1/scan", $cts.Token).Wait()
    $bytes = [Text.Encoding]::UTF8.GetBytes($StartJson)
    $socket.SendAsync([ArraySegment[byte]]::new($bytes), [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $cts.Token).Wait()
    $buffer = New-Object byte[] 65536
    try {
        while ($socket.State -eq [System.Net.WebSockets.WebSocketState]::Open) {
            $stream = New-Object System.IO.MemoryStream
            do {
                $task = $socket.ReceiveAsync([ArraySegment[byte]]::new($buffer), $cts.Token)
                $task.Wait()
                $stream.Write($buffer, 0, $task.Result.Count)
            } while (-not $task.Result.EndOfMessage)
            $text = [Text.Encoding]::UTF8.GetString($stream.ToArray())
            # Parsed with patterns rather than ConvertFrom-Json: a capture message carries
            # several MB of base64 images, more than Windows PowerShell's JSON reader allows.
            if ($text -notmatch '"type":"(\w+)"') { continue }
            switch ($Matches[1]) {
                "status" { if ($text -match '"state":"(\w+)"') { Write-Host "        scanner: $($Matches[1])" } }
                "error" {
                    $message = "unknown error"
                    if ($text -match '"message":"((?:[^"\\]|\\.)*)"') { $message = $Matches[1] }
                    throw "Scanner program reported: $message"
                }
                "captured" {
                    $pattern = '"position":"(\w+)","image":"[^"]*","width":(\d+),"height":(\d+),"dpi":(\d+),"nfiq2":(\d+),"liveness":"(\w+)"'
                    $fingers = foreach ($m in [regex]::Matches($text, $pattern)) {
                        [pscustomobject]@{
                            position = $m.Groups[1].Value; width = [int]$m.Groups[2].Value; height = [int]$m.Groups[3].Value
                            dpi = [int]$m.Groups[4].Value; nfiq2 = [int]$m.Groups[5].Value; liveness = $m.Groups[6].Value
                        }
                    }
                    return @($fingers)
                }
            }
        }
        throw "The scanner program closed the connection without a result."
    } finally {
        $socket.Dispose()
    }
}

Write-Host ""
Write-Host "Ulwembu fingerprint scanner program - test" -ForegroundColor White
Write-Host "==========================================="

# 1 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "1. Installed files" -ForegroundColor Cyan
if (-not $InstallDir) { $InstallDir = Find-InstallDir }
if (-not $InstallDir) {
    Fail "The scanner program isn't installed on this PC." "Run 1-Install-Scanner-Agent.cmd first."
    exit 1
}
$missing = @("scanner-agent.jar", "agent.yml", "jre\bin\javaw.exe", "IBScanUltimateJNI.dll", "IBScanUltimate.dll", "IBScanNFIQ2.dll") |
    Where-Object { -not (Test-Path (Join-Path $InstallDir $_)) }
if ($missing) { Fail ("Missing from {0}: {1}" -f $InstallDir, ($missing -join ", ")) "Run 1-Install-Scanner-Agent.cmd again." }
else { Pass "All program files present in $InstallDir" }

# 2 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "2. Automatic start" -ForegroundColor Cyan
$task = Get-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue
if ($task) { Pass "Starts automatically at sign-in (Task Scheduler: '$($script:TaskName)')" }
else { Fail "Automatic start isn't set up." "Run 1-Install-Scanner-Agent.cmd again." }

# 3 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "3. Scanner program running" -ForegroundColor Cyan
$health = Get-AgentHealth $Port
if (-not $health) {
    Write-Host "        Not answering yet; starting it..."
    if ($task) { Start-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue }
    $health = Wait-ForAgent $Port 30
    if (-not $health) {
        Start-Process -FilePath (Join-Path $InstallDir "start-agent.cmd") -WorkingDirectory $InstallDir -WindowStyle Hidden
        $health = Wait-ForAgent $Port 40
    }
}
if ($health) {
    Pass ("Scanner program {0} answering at http://127.0.0.1:{1}/ (station {2})" -f $health.agentVersion, $Port, $health.stationId)
} else {
    Fail "The scanner program isn't running and couldn't be started." ("Look at {0}\logs\scanner-agent.log" -f $InstallDir)
}

# 4 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "4. Integrated Biometrics libraries" -ForegroundColor Cyan
if (-not $health) {
    Fail "Can't check: the scanner program isn't running." ""
} elseif ($health.problem -and $health.problem -match "couldn't be loaded") {
    Fail $health.problem "Run 1-Install-Scanner-Agent.cmd again (it copies the libraries and the matching 32-bit Java)."
} else {
    Pass "Loaded"
}

# 5 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "5. Scanner on USB" -ForegroundColor Cyan
$usb = @(Get-IbUsbDevices)
if ($usb.Count -eq 0) {
    Write-Host "  INFO  Windows doesn't see an Integrated Biometrics device on USB right now." -ForegroundColor Yellow
} else {
    foreach ($device in $usb) {
        if ($device.Status -eq "OK") { Pass ("Windows sees '{0}' and its driver is working" -f $device.FriendlyName) }
        else { Fail ("Windows sees '{0}' but its driver status is {1}" -f $device.FriendlyName, $device.Status) "Run 1-Install-Scanner-Agent.cmd as administrator (it installs the USB driver), then unplug and replug the scanner." }
    }
}

# 6 -------------------------------------------------------------------------------------------
Write-Host ""
Write-Host "6. Scanner connected to the program" -ForegroundColor Cyan
if ($health) {
    if ($NonInteractive) { $health = Wait-ForScannerQuietly $Port 0; Show-ScannerBanner $health }
    else { $health = Wait-ForScannerInteractive $Port }
}
$connected = [bool]($health -and $health.deviceConnected)
if ($connected) { Pass ("Scanner ready: {0}" -f $health.deviceModel) }
else { Fail "No scanner connected." (Get-ScannerAdvice $health) }

# 7 -------------------------------------------------------------------------------------------
if ($SelfTest) {
    Write-Host ""
    Write-Host "7. Self-test: a full capture with a pretend scanner (no fingers needed)" -ForegroundColor Cyan
    $selfPort = 8098
    if (Get-PortOwner $selfPort) {
        Fail "Port $selfPort is busy, so the self-test can't run." "Close the program using port $selfPort and try again."
    } else {
        $java = Join-Path $InstallDir "jre\bin\java.exe"
        $selfLog = Join-Path $env:TEMP "ulwembu-scanner-selftest.log"
        $env:AGENT_DRIVER = "mock"; $env:AGENT_PORT = "$selfPort"; $env:AGENT_TRAY = "false"; $env:AGENT_STATION_ID = "SELF-TEST"
        $process = Start-Process -FilePath $java -WorkingDirectory $InstallDir -WindowStyle Hidden -PassThru -ArgumentList @(
            "-Xmx256m", "-jar", "`"$InstallDir\scanner-agent.jar`"", "--logging.file.name=`"$selfLog`"")
        Remove-Item Env:AGENT_DRIVER, Env:AGENT_PORT, Env:AGENT_TRAY, Env:AGENT_STATION_ID -ErrorAction SilentlyContinue
        try {
            if (-not (Wait-ForAgent $selfPort 60)) { throw "the pretend scanner program didn't start (log: $selfLog)" }
            $fingers = Invoke-AgentCapture $selfPort '{"type":"start","requestId":"self-test","mode":"RIGHT_FOUR"}' 30
            $names = ($fingers | ForEach-Object { "{0} ({1})" -f $_.position, $_.nfiq2 }) -join ", "
            if ($fingers.Count -eq 4) { Pass "Captured 4 fingers: $names" }
            else { Fail ("Expected 4 fingers, got {0}: {1}" -f $fingers.Count, $names) "Send $selfLog to support." }
        } catch {
            Fail ("Self-test capture failed: {0}" -f (Get-Reason $_)) "Send $selfLog to support."
        } finally {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
        }
    }
}

# 8 -------------------------------------------------------------------------------------------
if ($Capture) {
    Write-Host ""
    Write-Host "8. Real capture: both thumbs" -ForegroundColor Cyan
    if (-not $connected) {
        Fail "Skipped: no scanner connected." "Plug the scanner in and run this test again."
    } else {
        Write-Host "        >>> Place BOTH THUMBS side by side, flat on the scanner glass now (30 seconds). <<<" -ForegroundColor White
        try {
            $fingers = Invoke-AgentCapture $Port '{"type":"start","requestId":"thumbs-test","mode":"TWO_THUMBS","timeoutMs":30000}' 30
            foreach ($f in $fingers) {
                $quality = "Good"
                if ($f.nfiq2 -lt 30) { $quality = "POOR" } elseif ($f.nfiq2 -lt 50) { $quality = "Fair" }
                Write-Host ("        {0,-12} quality {1,3}/100 ({2}), fake-finger check: {3}, {4}x{5} px at {6} dpi" -f $f.position, $f.nfiq2, $quality, $f.liveness, $f.width, $f.height, $f.dpi)
            }
            $fake = @($fingers | Where-Object { $_.liveness -eq "FAKE" })
            if ($fingers.Count -ne 2) { Fail "Expected 2 thumbs, got $($fingers.Count)." "Try again with both thumbs flat on the glass." }
            elseif ($fake.Count -gt 0) { Fail "The scanner flagged a thumb as fake." "Clean the glass and try again with real thumbs." }
            else { Pass "Both thumbs captured" }
        } catch {
            Fail ("Capture failed: {0}" -f (Get-Reason $_)) "Try again; place both thumbs flat and hold still until the lights turn green."
        }
    }
}

# Summary ---------------------------------------------------------------------------------------
Write-Host ""
if ($script:failures -eq 0) {
    Write-Host "ALL CHECKS PASSED" -ForegroundColor Green
} else {
    Write-Host ("{0} CHECK(S) FAILED - see 'What to do' above." -f $script:failures) -ForegroundColor Red
}
Write-Host ("SCANNER STATUS: {0}" -f $(if ($connected) { "CONNECTED - " + $health.deviceModel } else { "NOT CONNECTED" }))
if ($health -and -not $NoBrowser -and -not $NonInteractive) {
    Write-Host ("Opening the test page: http://127.0.0.1:{0}/" -f $Port)
    Start-Process ("http://127.0.0.1:{0}/" -f $Port)
}
if ($script:failures -eq 0) { exit 0 } else { exit 1 }
