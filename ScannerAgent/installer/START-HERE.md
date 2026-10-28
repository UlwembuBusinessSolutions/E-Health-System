# Ulwembu fingerprint scanner – installation

This folder installs the **Ulwembu scanner program** on a Windows PC, so the
**Integrated Biometrics Kojak** fingerprint scanner (model KJ210DA-E00) can be used with
the Ulwembu E-Health system.

Everything needed is in this folder: the program, its own Java, the scanner's USB driver
and the scanner libraries. **No internet connection and nothing else needs to be installed.**

> Using an AI assistant to install it? Give it the file **`AI-INSTALL-GUIDE.md`**.

---

## Before you start

- A Windows 10 or Windows 11 PC (normal Intel/AMD PC, not ARM).
- The Kojak scanner and its USB cable. **Leave it unplugged until the installer asks for it.**
- Permission to approve "Do you want to allow this app to make changes?" (administrator).
- About 400 MB of free disk space.

## Install (about 2 minutes)

1. **Unzip** this folder somewhere, for example the Desktop.
   Don't run anything from inside the zip file itself.
2. **Double-click `1-Install-Scanner-Agent.cmd`.**
3. Windows asks *"Do you want to allow this app to make changes to your device?"*: click **Yes**.
4. The installer works through 9 steps. When it reaches step 9 it shows:

   ```
   SCANNER NOT CONNECTED
   ```

   Now **plug the Kojak into a USB port**, wait about 10 seconds, and press **ENTER**.
   Repeat until it shows:

   ```
   SCANNER CONNECTED
   Integrated Biometrics KOJAK (...)
   ```

5. The installer finishes with:

   ```
   SUCCESS: SCANNER PROGRAM INSTALLED AND RUNNING.
   SCANNER STATUS: CONNECTED - Integrated Biometrics KOJAK ...
   ```

   Press **Y** to open the scanner test page.

## Test it

**Double-click `2-Test-Scanner.cmd`.** Every check prints **PASS** or **FAIL** (with what to do),
and the test page opens. Full steps are in **`HOW-TO-TEST.md`**.

## What you'll see from now on

- **An icon by the clock** (bottom-right of the screen):
  - **Green** means the scanner is ready.
  - **Red** means the scanner isn't plugged in.
  - **Amber** means the scanner is plugged in but can't be used.
- **A Windows notification** when the program starts, and every time the scanner is plugged in
  or pulled out.
- **Right-click the icon** for:
  - *Open scanner test page*
  - *Check scanner now*
  - *Stop scanner program*
- The program **starts by itself** every time someone signs in to Windows.
- **Start menu, Ulwembu folder:**
  - *Start Ulwembu Scanner Agent*: use this if it was stopped.
  - *Test Ulwembu Scanner*
  - *Ulwembu Scanner Test Page*

## Using it in Ulwembu E-Health

Open Ulwembu E-Health in Chrome or Edge on this PC. When registering a patient or adding a
staff member, the **Fingerprints** section shows *"Scanner ready"*.

If the browser asks *"Allow this site to access other apps and services on this device?"*,
click **Allow**. That lets the website talk to the scanner program on this PC.

> The Fingerprints section appears only once the E-Health server has been updated to the
> version that includes fingerprints.

## If something goes wrong

| What you see | What to do |
|---|---|
| `SCANNER NOT CONNECTED – Windows can't see an Integrated Biometrics scanner on USB` | Plug the scanner in. Try a different USB port and the scanner's own cable. |
| `Windows sees the scanner ... but its driver isn't working` | Unplug the scanner, wait 5 seconds and plug it back in. If it continues, run `1-Install-Scanner-Agent.cmd` again and click **Yes**. |
| `INSTALLATION FAILED` | Read the red line above it. It says what to do. The full log path is printed under it. |
| The E-Health page says *"The scanner program isn't running on this PC"* | Start menu, Ulwembu, **Start Ulwembu Scanner Agent**. |
| Windows says *"Windows protected your PC"* | Click **More info**, then **Run anyway**. The package came from your Ulwembu contact. |

## Where things are

| | |
|---|---|
| Program | `C:\ScannerAgent` (or `%LOCALAPPDATA%\Ulwembu\ScannerAgent` if installed without administrator rights) |
| Settings | `C:\ScannerAgent\agent.yml` (run the installer again to change them) |
| Program log | `C:\ScannerAgent\logs\scanner-agent.log` |
| Install log | `%TEMP%\ulwembu-scanner-install.log` |
| Install result | `install-result.json` in this folder |
| Test page | http://127.0.0.1:8099/ |

## Remove it

Double-click **`3-Uninstall-Scanner-Agent.cmd`** and click **Yes**.
