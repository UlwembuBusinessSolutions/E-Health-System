# How to test the fingerprint scanner

Do these after installing (`1-Install-Scanner-Agent.cmd`). Each test says what "good" looks
like. Tick the boxes as you go.

---

## Test 1: Automatic checks (1 minute)

**Double-click `2-Test-Scanner.cmd`.**

It runs these checks and prints **PASS** or **FAIL** for each:

| # | Check | Good result |
|---|---|---|
| 1 | Installed files | `PASS  All program files present` |
| 2 | Automatic start | `PASS  Starts automatically at sign-in` |
| 3 | Program running | `PASS  Scanner program 1.1.0 answering at http://127.0.0.1:8099/` |
| 4 | Scanner libraries | `PASS  Loaded` |
| 5 | Scanner on USB | `PASS  Windows sees '...' and its driver is working` |
| 6 | Scanner connected | `PASS  Scanner ready: Integrated Biometrics KOJAK ...` |

If check 6 shows **SCANNER NOT CONNECTED**, plug the scanner in, wait 10 seconds and press
ENTER. It checks again each time.

The end should read:

```
ALL CHECKS PASSED
SCANNER STATUS: CONNECTED - Integrated Biometrics KOJAK ...
```

The test page then opens by itself.

- [ ] All checks passed

## Test 2: Capture on the test page (3 minutes)

The page is at **http://127.0.0.1:8099/** (Start menu, Ulwembu, *Ulwembu Scanner Test Page*).
Nothing on it is saved.

1. The top of the page shows a **green "SCANNER CONNECTED"** bar.
2. Click **1. Right hand (4 fingers)**. Put the 4 fingers of the right hand (not the thumb)
   flat on the glass. You'll see a live picture, then 4 fingerprints appear under
   **Right hand**.
3. Click **2. Left hand (4 fingers)** and do the same with the left hand.
4. Click **3. Both thumbs** and put both thumbs side by side on the glass.
5. The results show **10 of 10 fingers**.

**Check the names are right.** Each tile must show the finger it's named after:

- Right hand: **Index** is the finger next to the thumb, and **Little** is the smallest finger.
- Left hand: the same.

If a name is on the wrong finger, write down which. The Ulwembu developers can correct it
quickly.

**Check the quality badges:**
- **Good** (green) or **Fair** (amber) is fine.
- **Poor** (red): clean the glass, press a little firmer, choose that finger under
  *Capture one finger* and capture it again.
- **FAKE finger** should never appear for a real finger.

- [ ] 10 of 10 fingers captured
- [ ] Every finger shows under the correct name
- [ ] No Poor fingers left after recapturing

## Test 3: Plug and unplug notifications (1 minute)

1. **Unplug** the scanner. Within a few seconds:
   - a Windows notification says *"Scanner disconnected"*,
   - the icon by the clock turns **red**,
   - the test page bar turns red.
2. **Plug it back in.** Within about 10 seconds:
   - a notification says *"Scanner connected and ready"*,
   - the icon turns **green**.

- [ ] Both notifications appeared

## Test 4: Thumbs from the command line (1 minute, optional)

Open a Command Prompt in this folder and run:

```bat
2-Test-Scanner.cmd -Capture
```

When it says **Place BOTH THUMBS**, put both thumbs on the glass. Good result:

```
LEFT_THUMB   quality  64/100 (Good), fake-finger check: LIVE, ...
RIGHT_THUMB  quality  71/100 (Good), fake-finger check: LIVE, ...
PASS  Both thumbs captured
```

- [ ] Both thumbs captured

## Test 5: Starts by itself after a restart (2 minutes)

1. Restart the PC and sign in.
2. Within about a minute, a notification says *"The scanner program is running"*, and the
   icon appears by the clock.

- [ ] Started by itself after restart

## Test 6: Without the scanner (for checking the PC only)

This proves the program itself works on this PC, with no scanner and no fingers:

```bat
2-Test-Scanner.cmd -SelfTest
```

Good result: `PASS  Captured 4 fingers: ...` under check 7. With no scanner plugged in,
check 6 fails, and that's expected.

## Test 7: In Ulwembu E-Health

Do this once the E-Health server has the fingerprint update.

1. Open Ulwembu E-Health in Chrome or Edge on this PC and sign in.
2. Open a patient, find the **Fingerprints** card, and click **Recapture**. It shows
   *"Scanner ready: Integrated Biometrics KOJAK at <this PC's name>"*.
   - If the browser asks to allow access to apps on this device, click **Allow**.
3. Tick the consent box, then capture the right hand, left hand and thumbs.
4. Click **Save fingerprints**. It says *"Fingerprints saved"* and shows the 10 fingers.

- [ ] Saved in E-Health

---

## What to send back if something fails

1. A photo or screenshot of the red **FAIL** lines (and the "What to do" under them).
2. These two files:
   - `C:\ScannerAgent\logs\scanner-agent.log`
   - `install-result.json` from this folder
