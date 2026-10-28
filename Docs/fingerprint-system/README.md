# Reception fingerprint system

Capture fingerprints on reception PCs, match them on the local Java server, store them encrypted in AWS S3.

```
Reception PC (one per desk)                              Local server                        AWS (af-south-1)
┌──────────────────────────────────────────┐            ┌───────────────────────────┐       ┌──────────────┐
│ Browser: React app                       │──HTTPS───▶ │ Java backend :8080        │──────▶│ S3 bucket    │
│   │  HTTP  GET  localhost:8099/v1/health │  POST      │  - SourceAFIS matching    │ HTTPS │ (encrypted   │
│   │  WS    ws://localhost:8099/v1/scan   │            │  - AES-256 encryption     │       │  templates)  │
│   ▼                                      │            │  - disk + memory cache    │       └──────────────┘
│ Scanner agent :8099 (Windows service)    │            │  - DB: who/which finger   │
│   │  USB (vendor SDK)                    │            └───────────────────────────┘
│   ▼                                      │
│ Fingerprint scanner                      │
└──────────────────────────────────────────┘
```

| Folder | What it is | Runs on |
|---|---|---|
| `scanner-agent/` | Spring Boot app that drives the USB scanner, exposes it on `localhost:8099` | Every reception PC |
| `backend/` | Spring Boot REST API: enroll, verify, identify, delete; S3 storage | Local server |
| `frontend/` | React components + demo page | Served to reception browsers |
| `aws/` | One-time S3/IAM/KMS setup script and policies | Run once by an AWS admin |

---

## 1. What happens when the receptionist presses "Scan"

| # | From → To | Type | Call |
|---|---|---|---|
| 1 | React → agent | HTTP | `GET http://localhost:8099/v1/health` |
| 2 | React → agent | WebSocket | open `ws://localhost:8099/v1/scan`, send `{"type":"start"}` |
| 3 | Agent → scanner | USB | vendor SDK capture |
| 4 | Agent → React | WebSocket | `status` / `quality` messages, then `captured` (base64 PNG) |
| 5 | React → backend | HTTPS | `POST /api/v1/fingerprints/enroll`, `/verify` or `/identify` |
| 6 | Backend | – | builds a template from the image, encrypts it |
| 7 | Backend → S3 | HTTPS | upload (enroll) — verify/identify read from the local cache |
| 8 | Backend → React | HTTPS | result, e.g. `{"match": true}` |

The raw image is used only to build the template and is then discarded (unless you turn on `store-raw-image`).

### What each step does, in plain words

**Step 1 – Check the scanner is ready (React → agent, HTTP)**
Before doing anything, React asks the small agent program on the same reception PC: "Are you running, and is a
scanner plugged in?" The agent replies with its version, the desk name (`stationId`) and whether the scanner is connected.
This lets the screen show a clear message ("Scanner app not running", "Plug in the scanner") instead of failing silently.
*Code:* `checkAgent()` in `frontend/src/fingerprint/scannerAgent.js` → `HealthController.java` in the agent.

**Step 2 – Ask the agent to start scanning (React → agent, WebSocket)**
React opens a WebSocket, a connection that stays open so the agent can keep sending updates, and sends
`{"type":"start"}`. A normal HTTP request could only give one answer at the end; the WebSocket lets the receptionist
see progress while the person is putting their finger down.
*Code:* `startScan()` in `scannerAgent.js` → `ScanWebSocketHandler.java` in the agent.

**Step 3 – The agent operates the scanner (agent → scanner, USB)**
The agent uses the scanner manufacturer's SDK (their software library) to switch the scanner on, wait for a finger,
take the picture and measure its quality. This is the only part that is specific to your scanner brand.
*Code:* a `ScannerDriver` class (the mock for testing, or your vendor's driver).

**Step 4 – Live updates, then the fingerprint (agent → React, WebSocket)**
While scanning, the agent sends small messages such as "Place your finger", "Finger detected" and
"Press a bit firmer" (with a quality score), which React shows on screen. When it has a good scan, it sends the
fingerprint picture as a PNG image encoded as text (base64), plus its resolution (dpi), quality score and desk name.
Then the WebSocket is closed. If something goes wrong (timeout, cancelled, scanner unplugged), it sends an `error`
message instead.
*Code:* `useScanner.js` turns these messages into the status text, quality bar and preview on screen.

**Step 5 – Send the fingerprint to the server (React → backend, HTTPS)**
React posts the fingerprint to the Java backend on the local server. Which endpoint depends on the screen:
- `/enroll` – save this person's finger for the first time (needs a person ID and which finger)
- `/verify` – "Is this really person X?" Compares only against X's saved fingers.
- `/identify` – "Who is this?" Compares against everyone saved (e.g. check-in).

The receptionist's login token goes with the request, so the server knows who did it.
*Code:* `fingerprintApi.js` → `FingerprintController.java`.

**Step 6 – Turn the picture into a template and protect it (inside the backend)**
The backend doesn't compare pictures. It extracts a **template**: a list of the finger's unique features (where ridges
end and split). Templates are small (a few KB), and the picture can't be rebuilt from one. For enrollment, the template is then
**encrypted** with the server's secret key (AES-256), so it is unreadable to anyone without that key, including AWS.
*Code:* `MatchingEngine.java` (template) and `TemplateEncryptor.java` (encryption).

**Step 7 – Store or look up (backend → S3, HTTPS)**
- **Enroll:** the encrypted template is uploaded to S3 under a random file name (nothing in S3 shows whose it is),
  and a copy is kept on the server's disk. The database records *which person and finger* that file belongs to.
- **Verify / identify:** nothing is downloaded. The server already has every template in memory (loaded from its disk copy
  at startup), so matching is fast and **keeps working if the internet is down**. S3 is the safe master copy and backup.

*Code:* `S3TemplateStorage.java`, `CachingTemplateStorage.java`, `FingerprintService.java`.

**Step 8 – Send back the answer (backend → React, HTTPS)**
The backend compares the new template with the stored ones and gets a **similarity score**. At or above the threshold
(40 by default) counts as a match. It records the attempt in the audit table, then replies, e.g.
- enroll: `{"fingerprintId": 7, "userId": "EMP-1042", "finger": "RIGHT_INDEX"}`
- verify: `{"match": true, "score": 63.2, "matchedFinger": "RIGHT_INDEX"}`
- identify: `{"match": true, "userId": "EMP-1042", "finger": "RIGHT_INDEX", "score": 71.5}`

React shows the result: "Identity confirmed", "Recognised: EMP-1042", "Fingerprint not recognised", and so on.

### Which steps stay on the reception PC?

Steps 1–4 never leave the reception PC (`localhost`). Only steps 5 and 8 cross the office network to the server, over
HTTPS, and only step 7 (enrollment) goes out to the internet.

---

## 2. Try it on one computer (no scanner, no AWS)

Needs JDK 21, Maven, Node 18+.

```bash
# Terminal 1 - backend (H2 database + local folder instead of PostgreSQL + S3)
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=local

# Terminal 2 - scanner agent with the mock scanner
cd scanner-agent
mvn spring-boot:run

# Terminal 3 - React
cd frontend
npm install
npm run dev          # open http://localhost:5173
```

Enter a person ID (e.g. `EMP-1`), tick consent, press **Scan to enroll**. Then try **Verify** with the same ID and **Identify**.
The mock scanner returns the same generated fingerprint every time, so verify/identify will match. Because of that,
enrolling a *second person* with the mock is correctly rejected as `DUPLICATE_FINGERPRINT`. To test with a
real image, set `agent.mock-image-path` in `scanner-agent/src/main/resources/application.yml`.

---

## 3. AWS S3 setup (once)

1. Edit `aws/backend-iam-policy.json`: replace `ACCOUNT_ID` and `KEY_ID` (you get the key from step 2, so run the script, then update the policy and re-run the last part).
2. Run `aws/setup-s3.sh` as an AWS admin. It:
   - creates a KMS key and the bucket in **af-south-1 (Cape Town)**, so data stays in South Africa (POPIA)
   - blocks all public access
   - turns on versioning and default KMS encryption
   - denies non-HTTPS access and unencrypted uploads
   - creates an IAM user `fingerprint-backend` that can only touch `fingerprints/*`
3. Put the printed access key on the backend server as environment variables (never in code or Git).

---

## 4. Backend on the local server

Environment variables:

| Variable | Example |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/fingerprint` |
| `DB_USER` / `DB_PASSWORD` | |
| `S3_BUCKET` | `company-fingerprints` |
| `S3_KMS_KEY_ID` | `arn:aws:kms:af-south-1:...:key/...` |
| `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | from step 3 |
| `FINGERPRINT_ENCRYPTION_KEY` | output of `openssl rand -base64 32` |

> **Back up `FINGERPRINT_ENCRYPTION_KEY` somewhere safe** (e.g. AWS Secrets Manager or a password vault).
> Without it, every stored fingerprint is unreadable and everyone must re-enroll.

```bash
cd backend
mvn package
java -jar target/fingerprint-backend-1.0.0.jar
```

Also:

- **HTTPS**: give the server a certificate the reception PCs trust (internal CA) and enable the `server.ssl` block in `application.yml`. Browsers only grant the localhost permission to secure pages.
- **Serve React from the backend**: `cd frontend && npm run build`, copy `frontend/dist/*` into `backend/src/main/resources/static/`, rebuild. The app is then at `https://fingerprint.company.local` and needs no CORS. Set `VITE_API_URL=` (empty) before building.
- **Login**: add Spring Security (or your existing auth) so only logged-in receptionists can call `/api/**`. The logged-in user is written to the audit table. In React, call `setTokenProvider(() => yourToken)` from `fingerprintApi.js`.
- **Cache folder**: `/var/lib/fingerprint/cache` must be writable. It holds encrypted copies so reception keeps working when the internet is down. Only **enrolling** needs the internet (it must reach S3).

---

## 5. Reception PCs

### Build once (on a Windows machine with JDK 21 + Maven)

```bat
scanner-agent\install\build-windows.bat
```

This creates `C:\ScannerAgent-dist` with the agent and a bundled Java runtime (reception PCs don't need Java).
Add to that folder:
- [WinSW](https://github.com/winsw/winsw/releases) `WinSW-x64.exe`, renamed to `ScannerAgent.exe`
- your scanner vendor's SDK DLLs

### Install on each reception PC

1. Install the scanner manufacturer's **driver**.
2. Copy the folder to `C:\ScannerAgent`.
3. Edit `C:\ScannerAgent\agent.yml`: set a unique `station-id` (e.g. `RECEPTION-02`), your web app address in `allowed-origins`, and your `driver`.
4. As administrator: `C:\ScannerAgent\ScannerAgent.exe install` then `ScannerAgent.exe start`.
5. Double-click `scanner-agent/install/allow-localhost-chrome.reg` (edit the address first), or push the same `LocalNetworkAccessAllowedForUrls` policy via Group Policy / Intune. Without it, Chrome/Edge will show a one-time "allow access to apps on this device" prompt.
6. Test: open `http://localhost:8099/v1/health` on that PC. You should see `"deviceConnected": true`.

> Some vendor SDKs can't see USB devices from a Windows service. If health shows `deviceConnected: false`
> with the scanner plugged in, run the agent with Task Scheduler "At log on" for the reception user instead.

The agent listens on `127.0.0.1` only, so nothing else on the network can reach the scanner, and it refuses
any web page that isn't on its `allowed-origins` list.

---

## 6. Plugging in your real scanner

Only one file changes. Everything else (WebSocket protocol, backend, React) stays the same.

1. Install the vendor's Java SDK (jar + DLLs). Add the jar to `scanner-agent/pom.xml` (example in the comments there).
2. Start from `scanner-agent/vendor-drivers/SecuGenScannerDriver.java.example`. It's written for SecuGen; for
   another vendor, keep the structure and replace the SDK calls (open device → capture grayscale image → get quality → close).
3. Move it to `src/main/java/com/company/fingerprint/agent/driver/`, enable it in `config/DriverConfig.java`, set `driver:` in `agent.yml`.
4. Set the correct `dpi` (most optical scanners are 500).

---

## 7. API reference

### Scanner agent (on each reception PC)

`GET http://localhost:8099/v1/health`
```json
{ "agentVersion": "1.0.0", "stationId": "RECEPTION-01", "deviceConnected": true, "deviceModel": "...", "busy": false }
```

`ws://localhost:8099/v1/scan`

| Direction | Message |
|---|---|
| React → agent | `{"type":"start","requestId":"a1b2","timeoutMs":15000}` |
| React → agent | `{"type":"cancel","requestId":"a1b2"}` |
| agent → React | `{"type":"status","requestId":"a1b2","state":"WAITING_FOR_FINGER"}` (also `FINGER_DETECTED`, `PROCESSING`) |
| agent → React | `{"type":"quality","requestId":"a1b2","score":35,"ok":false,"message":"Press a bit firmer"}` |
| agent → React | `{"type":"captured","requestId":"a1b2","image":"<base64 PNG>","width":300,"height":400,"dpi":500,"quality":82,"stationId":"RECEPTION-01"}` |
| agent → React | `{"type":"error","requestId":"a1b2","code":"TIMEOUT","message":"..."}` |

Error codes: `NO_DEVICE`, `TIMEOUT`, `BUSY`, `LOW_QUALITY`, `CANCELLED`, `BAD_REQUEST`, `SDK_ERROR`.

### Backend (local server)

| Method | Path | Body | Response |
|---|---|---|---|
| POST | `/api/v1/fingerprints/enroll` | `{userId, finger, image, dpi, quality, stationId}` | `201 {fingerprintId, userId, finger}` |
| POST | `/api/v1/fingerprints/verify` | `{userId, image, dpi, stationId}` | `{match, score, matchedFinger}` |
| POST | `/api/v1/fingerprints/identify` | `{image, dpi, stationId}` | `{match, userId, finger, score}` |
| GET | `/api/v1/users/{userId}/fingerprints` | – | `[{id, finger, quality, stationId, enrolledBy, createdAt}]` |
| DELETE | `/api/v1/fingerprints/{id}` | – | `204` |

`finger` is one of `RIGHT_THUMB … RIGHT_LITTLE`, `LEFT_THUMB … LEFT_LITTLE`.
Errors return `{"code": "...", "message": "..."}`: `LOW_QUALITY` (422), `INVALID_IMAGE` (422/400),
`ALREADY_ENROLLED` (409), `DUPLICATE_FINGERPRINT` (409), `NOT_ENROLLED` (404), `NOT_FOUND` (404),
`VALIDATION_ERROR` (400), `STORAGE_UNAVAILABLE` (503).

---

## 8. Security and POPIA checklist

- [ ] Consent recorded before enrolling (the enroll screen has a consent checkbox; store the consent in your own records too)
- [ ] Bucket in `af-south-1`, public access blocked, KMS encryption, HTTPS-only policy (done by `setup-s3.sh`)
- [ ] Templates encrypted with AES-256-GCM **before** upload (double encryption with KMS)
- [ ] S3 object names are random UUIDs, so nothing in S3 reveals who a fingerprint belongs to
- [ ] Encryption key and AWS keys in environment variables / Secrets Manager, never in Git
- [ ] Backend API behind login; audit table `fingerprint_audit` records every enroll/verify/identify/delete with who, where and when
- [ ] Deleting a fingerprint removes all S3 versions, the cache copy, the in-memory copy and the DB row
- [ ] Agent bound to `127.0.0.1` and locked to your web app's origin
- [ ] Web app served over HTTPS on the local network

---

## 9. Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| "The scanner app is not running on this PC…" | Agent service stopped (`services.msc` → Fingerprint Scanner Agent), or Chrome blocked localhost → apply the `.reg` policy / click Allow in the prompt |
| WebSocket closes immediately | The page's address isn't in `allowed-origins` (must match exactly, including `https://` and port) |
| `deviceConnected: false` | Scanner driver not installed, USB unplugged, or SDK can't run as a service (see section 5) |
| Verify says "does not match" for the right person | Low-quality scans: clean the sensor, press flat; consider enrolling 2 fingers. Tune `match-threshold` (higher = stricter, 40 is default) |
| Enroll fails with `STORAGE_UNAVAILABLE` | Server can't reach S3 (internet, credentials, or IAM policy) |
| Backend won't start: encryption key error | `FINGERPRINT_ENCRYPTION_KEY` missing or not 32 bytes base64 |

Agent logs: `C:\ScannerAgent\logs\scanner-agent.log`.
