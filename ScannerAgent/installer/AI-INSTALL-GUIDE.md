# AI assistant guide: install and verify the Ulwembu scanner program

You are installing the Ulwembu fingerprint scanner program on this Windows PC for a person
who has an **Integrated Biometrics Kojak (KJ210DA-E00)** fingerprint scanner. **Assume the
scanner has never been set up on this PC: no driver and no software.** This package
installs both.

Follow the steps **in order**. Each step lists the exact command, the output that means
success, and what to do otherwise. Do not improvise around a failure: use the table at the end.

## Rules

- **Do not** install Java, download anything, or edit files in this folder. Everything is
  bundled, and the installer refuses modified files (SHA256 check).
- **Do not** use a 64-bit Java with these files. The scanner libraries are 32-bit, and the
  bundled 32-bit Java 17 is the only one that works.
- **Do not** move DLLs or `jre\` out of the install folder.
- Run commands from **Windows PowerShell or Command Prompt**. The `.cmd` files call
  Windows PowerShell 5.1 themselves, so PowerShell 7 isn't needed.
- The person must physically **plug in the scanner** and, for the capture test, **place their
  thumbs**. Ask them, and wait for their answer.
- `PKG` below means the full path of this folder (the one containing this file).

---

## Step 0: Get the folder ready

If you were given a `.zip`, extract it first. Never run from inside a zip:

```powershell
Expand-Archive -Path "<path>\ulwembu-scanner-agent-1.1.0.zip" -DestinationPath "$env:USERPROFILE\Desktop" -Force
```

Check that `PKG` contains `1-Install-Scanner-Agent.cmd`, `scripts\`, `app\`, `driver\` and
`SHA256SUMS.txt`.

Ask the person: **"Please keep the fingerprint scanner unplugged for now. I'll tell you when to plug it in."**

## Step 1: Install (needs administrator)

The driver install needs administrator rights. Check whether your shell already has them:

```powershell
([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
```

**If `True`**, run the installer directly and read its output:

```powershell
& "PKG\1-Install-Scanner-Agent.cmd" -NonInteractive -WaitForScannerSeconds 5
```

**If `False`**, tell the person: *"Windows will ask 'Do you want to allow this app to make
changes?'. Please click Yes."* Then run:

```powershell
Start-Process -FilePath "PKG\1-Install-Scanner-Agent.cmd" -ArgumentList "-NonInteractive -WaitForScannerSeconds 5" -Verb RunAs -Wait
Get-Content "PKG\install-result.json"
```

(The installer runs in its own administrator window, so read the result from
`install-result.json`.)

**Success** means the output ends with `SUCCESS: SCANNER PROGRAM INSTALLED AND RUNNING.`,
or `install-result.json` has `"status": "INSTALLED"`.

| Exit code / `status` | Meaning | Next |
|---|---|---|
| `0`, `scannerConnected: true` | Installed, scanner already working | Go to Step 3 |
| `2`, `scannerConnected: false` | Installed, scanner not plugged in yet (expected now) | Go to Step 2 |
| `1`, `"status": "FAILED"` | Install failed | Read `message`, then use the table at the end |

Also check `machineWide` is `true`. If it's `false`, the person refused the permission
prompt, so the USB driver was **not** installed. Ask them to accept it, then repeat Step 1.

## Step 2: Connect the scanner

Ask the person: **"Please plug the fingerprint scanner into a USB port now, wait about
10 seconds, and tell me when it's done."** After they confirm, run:

```powershell
& "PKG\2-Test-Scanner.cmd" -NonInteractive -NoBrowser
```

| Output | Meaning | Next |
|---|---|---|
| `PASS  Scanner ready: Integrated Biometrics KOJAK ...` and `ALL CHECKS PASSED` | Working | Go to Step 3 |
| `Windows can't see an Integrated Biometrics scanner on USB` | Not plugged in or bad cable/port | Ask them to try another USB port and the scanner's own cable, then rerun |
| `Windows sees '...' but its driver status is Error/Unknown` | Plugged in before the driver | Ask them to unplug, wait 5 s, replug, then rerun. Still failing: repeat Step 1 as administrator |
| `The scanner is plugged in but couldn't be opened` | Another program is using the scanner | Ask them to close other fingerprint software, then rerun |

The person also gets a Windows notification *"Scanner connected and ready"*, and the icon by
the clock turns green.

## Step 3: Prove a capture works (no fingers needed)

```powershell
& "PKG\2-Test-Scanner.cmd" -SelfTest -NonInteractive -NoBrowser
```

Success: `PASS  Captured 4 fingers: RIGHT_INDEX (..), RIGHT_MIDDLE (..), RIGHT_RING (..), RIGHT_LITTLE (..)`.
This uses a pretend scanner on port 8098 to prove the program, its Java and its connection
work on this PC. It doesn't touch the real scanner.

## Step 4: Real capture with the scanner

Ask the person: **"When you're ready, I'll start a capture. Then place both thumbs side by
side, flat on the scanner glass, and hold still until the lights turn green."** Then run:

```powershell
& "PKG\2-Test-Scanner.cmd" -Capture -NonInteractive -NoBrowser
```

Success: `PASS  Both thumbs captured`, with one line per thumb such as
`LEFT_THUMB quality  64/100 (Good), fake-finger check: LIVE`.

- **`POOR`** quality: ask them to clean the glass and press a little firmer, then rerun.
- **`TIMEOUT`**: they didn't place their thumbs within 30 seconds. Rerun.

## Step 5: Visual check (with the person)

```powershell
Start-Process "http://127.0.0.1:8099/"
```

Ask them to do the three captures on the page, then confirm **the names match the real
fingers**. For example, on the right hand the tile labelled *Index* must show the finger next
to the thumb. If names are swapped, report it to the Ulwembu developers. It's a one-line fix
on their side.

## Step 6: Report back

Tell the person, in plain words:

- whether it's installed (`install-result.json`: `status`, `installDir`),
- the scanner model shown (`deviceModel`),
- the results of Steps 3–5,
- that the program now starts by itself at every sign-in, with an icon by the clock.

---

## Failure table

| Message (exact text appears in output) | Cause | Fix |
|---|---|---|
| `SHA256SUMS.txt is missing` / `Missing package file` / `Damaged package file` | Incomplete copy or bad unzip | Extract the zip again into a new folder; rerun Step 1 |
| `Windows 10 or 11 is required` | Old Windows | Not supported |
| `ARM-based Windows PCs aren't supported` | ARM PC | Not supported (driver is Intel/AMD only) |
| `Not enough disk space` | Under 400 MB free | Free space, then rerun |
| `Port 8099 is in use by '<name>'` | Another program on the port | Close that program (or `Stop-Process -Name <name>` if it's safe), then rerun |
| `A scanner program started by another Windows user is still running` | Other user signed in | Run Step 1 as administrator, or sign the other user out |
| `The USB driver couldn't be installed (pnputil exit code N)` | Driver blocked | Rerun Step 1 as administrator; if it persists, report the code |
| `The scanner program didn't start` | See the log lines it prints | Report the printed log lines; check `C:\ScannerAgent\logs\scanner-agent.log` |
| `can't load the Integrated Biometrics libraries` | Files removed by antivirus, or wrong Java | Rerun Step 1 (it recopies everything); check antivirus quarantine for `IBScan*.dll` |
| `Self-test capture failed` | Program can't capture | Report the message and `%TEMP%\ulwembu-scanner-selftest.log` |

## Useful facts

| | |
|---|---|
| Install folder | `C:\ScannerAgent` (as administrator); `%LOCALAPPDATA%\Ulwembu\ScannerAgent` (without) |
| Runs as | Task Scheduler task **"Ulwembu Scanner Agent"**, started at every sign-in |
| Address | `http://127.0.0.1:8099/` (only reachable from this PC) |
| Health check | `Invoke-RestMethod http://127.0.0.1:8099/v1/health` returns `deviceConnected`, `deviceModel`, `problem` |
| Logs | `<install folder>\logs\scanner-agent.log`, `%TEMP%\ulwembu-scanner-install.log` |
| Settings | `<install folder>\agent.yml`. To change them, rerun the installer with `-StationId NAME` or `-AllowedOrigins "https://site1","https://site2"` |
| Uninstall | `& "PKG\3-Uninstall-Scanner-Agent.cmd" -NonInteractive` (add `-RemoveDriver` to remove the USB driver too) |
