# Ulwembu fingerprint scanner agent

A small program that runs on each PC with a fingerprint scanner plugged in. A web page
can't talk to a USB scanner, so the E-Health web app talks to this agent on
`127.0.0.1:8099` instead, and the agent drives the scanner through the Integrated
Biometrics (IB) IBScanUltimate SDK.

```
Browser (E-Health app) ──WebSocket──▶ scanner agent (127.0.0.1:8099) ──USB──▶ IB Kojak
        │
        └──HTTPS──▶ E-Health backend ──▶ S3 (fingerprints/, encrypted by the backend)
```

The agent only captures. It never stores fingerprints or talks to the backend: it hands
each placement's images to the browser, and the browser saves them through the backend.

## What it does

Captures in the standard **4-4-2** order: right four fingers, left four fingers, then both
thumbs. The SDK splits each placement into single fingers, and for every finger the agent:

- scores quality with **NFIQ 2** (0–100; under 30 is poor),
- checks for a **fake finger** (IB's presentation attack detection),
- lights that finger **green or red** on the Kojak.

Single-finger capture is also supported, for recapturing one finger or for people who
can't place a whole hand. A finger the operator marks missing (amputated, injured) is
left out of its slap, so the scanner expects one finger fewer.

It also shows a **tray icon** (green ready / red not connected / amber unusable), with a Windows
notification when it starts and whenever the scanner is plugged in or pulled out
(`status/ScannerStatusMonitor`, `status/TrayNotifier`). And it serves a **scanner test page** at
`http://127.0.0.1:8099/` (`src/main/resources/static/index.html`) for checking a scanner with
nothing else installed.

## Hand-over installer (what to give a scanner PC)

`installer/` holds the double-click installer: `1-Install-Scanner-Agent.cmd`,
`2-Test-Scanner.cmd`, `3-Uninstall-Scanner-Agent.cmd`, their PowerShell scripts, and the
person- and AI-facing docs (`START-HERE.md`, `AI-INSTALL-GUIDE.md`, `HOW-TO-TEST.md`). To build
the complete folder and zip, with jar, 32-bit JRE, IB DLLs, signed USB driver and checksums:

```powershell
mvn -DskipTests package
.\installer\Build-Package.ps1 -Jre "C:\path\to\jdk-17.0.x+y-jre"   # 32-bit Temurin 17
# -> deploy\ulwembu-scanner-agent-<version>\ and deploy\ulwembu-scanner-agent-<version>.zip
```

## Important: the IB SDK here is 32-bit

Every DLL in `Docs/fingerprint-system/IBScanUltimateSDK` is **32-bit (x86)**. A 32-bit DLL
only loads into a **32-bit Java**, and Java 17 is the newest release still shipped as a
32-bit Windows runtime. That's why the agent targets Java 17, not the backend's 21.

- With this SDK: run the agent on **Eclipse Temurin 17 JRE, Windows x86 (32-bit)**
  ([adoptium.net](https://adoptium.net/temurin/releases/?os=windows&arch=x86&version=17&package=jre)).
- If you get IB's **64-bit** SDK: point `-Dibscan.sdk.dir` at it and use any 64-bit Java 17+.

`build-dist.ps1` refuses to package a runtime and SDK of different bitness.

## Build (developer PC)

Needs JDK 17+ and Maven. The build reads the SDK jars straight from
`Docs/fingerprint-system/IBScanUltimateSDK`, which isn't in git (vendor licence); pass
`-Dibscan.sdk.dir=...` if your copy lives elsewhere.

```bash
cd ScannerAgent
mvn -DskipTests package                      # target/scanner-agent.jar
```

Without a scanner, run it with the mock driver, which fakes a Kojak (and sometimes returns
a poor finger, so recapture can be tried):

```bash
AGENT_DRIVER=mock java -jar target/scanner-agent.jar
# http://127.0.0.1:8099/v1/health
```

## Package for the scanner PCs

```powershell
.\install\build-dist.ps1 -Jre "C:\path\to\jdk-17.0.x+y-jre"   # the 32-bit Temurin 17 JRE
```

That produces `target/ScannerAgent-dist/`: the jar, `agent.yml`, `start-agent.cmd`, the IB
DLLs and `jre\`. Check the IB EULA covers shipping those DLLs to your sites.

## Install on each scanner PC

1. Install IB's USB driver: `IBScanUltimateSDK\Driver\IBScanDriver Setup.msi`.
2. Copy `ScannerAgent-dist` to `C:\ScannerAgent`.
3. Edit `C:\ScannerAgent\agent.yml`:
   - `station-id`: unique per desk, for example `RECEPTION-02`. It's recorded with every capture.
   - `allowed-origins`: the exact address staff open the E-Health app from, such as
     `https://ehealth.ulwembu.com`. Every other web page is refused.
4. Start it whenever the receptionist logs on (run once, as that user):
   ```bat
   schtasks /Create /TN "Ulwembu Scanner Agent" /TR "C:\ScannerAgent\start-agent.cmd" /SC ONLOGON /RL LIMITED
   ```
   Running at log-on rather than as a Windows service avoids USB devices that a service
   session can't see.
5. Check: open `http://127.0.0.1:8099/v1/health` on that PC. `"deviceConnected": true`
   means it's ready. The web app shows the same status above the capture buttons.

## Settings

| Setting (`agent.yml`) | Env var | Default | |
|---|---|---|---|
| `agent.station-id` | `AGENT_STATION_ID` | `RECEPTION-01` | Desk name stored with captures |
| `agent.allowed-origins` | `AGENT_ALLOWED_ORIGINS` | `http://localhost:5173` | Web app origins allowed to use the scanner |
| `agent.driver` | `AGENT_DRIVER` | `mock` | `ibscan` for the Kojak |
| `server.port` | `AGENT_PORT` | `8099` | Must match the web app's `VITE_SCANNER_AGENT_URL` |
| `agent.min-nfiq2` | | `30` | Red/green light cut-off; same as the backend's |
| `agent.ibscan.spoof-detection` | | `true` | Fake-finger check |
| `agent.ibscan.spoof-level` | | `5` | 1 (lenient) to 10 (strict) |

The agent only ever listens on `127.0.0.1`, so nothing else on the network can reach it.

## Protocol

`GET /v1/health` returns
`{ agentVersion, stationId, deviceConnected, deviceModel, busy, problem }`.

`ws://127.0.0.1:8099/v1/scan`, one placement per `start`:

| Direction | Message |
|---|---|
| browser → agent | `{"type":"start","requestId":"r1","mode":"RIGHT_FOUR","skip":["RIGHT_RING"]}` |
| browser → agent | `{"type":"start","requestId":"r2","mode":"SINGLE","finger":"LEFT_THUMB"}` |
| browser → agent | `{"type":"cancel","requestId":"r1"}` |
| agent → browser | `status` (`WAITING_FOR_FINGERS`, `FINGERS_DETECTED`, `PROCESSING`) |
| agent → browser | `preview` (live frame + per-finger placement quality) |
| agent → browser | `fingerCount` (`TOO_FEW_FINGERS`, ...) |
| agent → browser | `captured` (`slapImage` + `fingers[]`: position, PNG, size, dpi, nfiq2, liveness) |
| agent → browser | `error` (`NO_DEVICE`, `TIMEOUT`, `BUSY`, `CANCELLED`, `BAD_REQUEST`, `WRONG_FINGER_COUNT`, `SDK_ERROR`) |

Modes: `RIGHT_FOUR`, `LEFT_FOUR`, `TWO_THUMBS`, `SINGLE`.

## Troubleshooting

| What you see | Cause |
|---|---|
| Web app: "The scanner program isn't running on this PC" | Agent not started (check Task Scheduler), or the page's address isn't in `allowed-origins` |
| Health: "The Integrated Biometrics SDK couldn't be loaded" | DLLs missing from `C:\ScannerAgent`, or a 64-bit Java with the 32-bit SDK (`logs\scanner-agent.log` says "Can't load IA 32-bit .dll") |
| Health: "No Integrated Biometrics scanner is plugged into this PC" | Scanner unplugged, or IB's USB driver not installed |
| "The scanner found 3 finger(s) but 4 were expected" | A finger was lifted, or one is genuinely missing: mark it missing in the web app first |
| Fingers labelled on the wrong hand position | Check once on a real Kojak; the mapping lives only in `CaptureMode.platenOrder()` |

Logs: `C:\ScannerAgent\logs\scanner-agent.log`.
