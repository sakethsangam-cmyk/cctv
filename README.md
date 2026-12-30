# Saketh CCTV — local two-camera starter
Turn two unused Android phones into camera senders and watch them from a laptop, tablet, or main phone. The project is designed for an entrance and counter, but can be used in any space you are authorized to monitor.

## What's included
- Native Android Java camera sender (Android 6.0 or later).
- Python server and mobile-friendly web viewer, no separate frontend installation.
- Two camera slots, independent camera tokens, viewer password, online status.
- Repeated JPEG live frames around 2 frames per second per phone under good Wi-Fi conditions.
- Motion-triggered still-image snapshots, oldest snapshots automatically removed after seven days or when the 500-file cap is reached (checked on startup, snapshot creation and event-list requests).
- Server integration test.

This is a prototype, not a certified security system. It does not include audio, continuous video recordings, person detection, night vision, push alerts, background capture, or cloud access by default. The camera app must stay open in the foreground. This archive contains source, not a compiled APK.

## 1. Run the server (Windows, Linux, or macOS)
Install Python 3.10+ and open a terminal in the extracted `SakethCCTV/server` folder.

Windows:
```powershell
py -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe server.py
```

Linux / macOS:
```bash
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python server.py
```

The first startup creates random secrets in `server/data/config.json` and prints them in the terminal. Keep this file private. Never share the tokens or password. Do not commit the data folder to Git.

Find the laptop's local Wi-Fi IPv4 address: Windows `ipconfig`; Linux `hostname -I`; macOS System Settings → Wi-Fi → Details → TCP/IP. For example, if your laptop IP is 192.168.1.10, both phones and the viewer use `http://192.168.1.10:8080`. The laptop itself can open `http://localhost:8080`.

Connect all devices to the same trusted Wi-Fi. If the firewall prompts, allow TCP port 8080 on the trusted/private network only. Do not forward this port on your router.

## 2. Build the Android APK
1. Install Android Studio on your computer with JDK 17 and Android SDK Platform 35. Open the extracted `SakethCCTV/android` folder as a project.
2. Allow Gradle sync (internet required for initial build). This project uses Android Gradle Plugin 8.7.3; if Studio asks for a Gradle distribution, use Gradle 8.9 through **Settings → Build, Execution, Deployment → Build Tools → Gradle**. A Gradle wrapper is not bundled.
3. Choose Build → Build App Bundle(s) / APK(s) → Build APK(s), or use the IDE's Build menu equivalent.
4. Locate `android/app/build/outputs/apk/debug/app-debug.apk` and transfer it to both of your own phones. Allow installation from the transfer app only as needed, then disable that installation permission again.
5. Launch Saketh CCTV and grant camera permission. Enter the laptop's server address, select Camera 1 / Camera 2 and copy the corresponding secret from the laptop terminal. Press Start camera.
6. Repeat on the second phone using the other token and slot. Keep both camera apps visibly open. Mount each in landscape and reorient if needed so the image is upright.

This project uses Android's older camera API for simplicity; actual compatibility, preview orientation and performance vary by device. No Android SDK was available in the creation environment, so the APK and physical camera capture have not been built or hardware-tested.

## 3. Watch cameras
Open the server URL in a browser on your main phone or computer, then enter the viewer credentials (username admin, generated password). Motion snapshots appear below the camera feeds and can be opened individually. The server should remain running; if the laptop sleeps or Wi-Fi drops, cameras go offline.

## Motion tuning
Stop the server before editing `server/data/config.json`. Set motion_threshold (0–255 mean brightness change, default 12), snapshot_cooldown (seconds, default 10), retention_days (default 7), and max_snapshots (default 500), then restart. Sudden light changes may trigger motion, and small movements may be missed. This is not human detection.

## Security, privacy and continuous use
- This private LAN version uses HTTP, which does not encrypt camera feeds, passwords or tokens in transit. Use only an isolated trusted Wi-Fi network; never expose it directly to the public internet.
- For remote viewing, use an authenticated VPN to the trusted network and add transport encryption before production use. A public Vercel deployment cannot replace the persistent local recording server.
- Keep phones, laptop and router updated; use strong Wi-Fi security. Keep passwords private and rotate a lost token by editing the config after stopping the server.
- Use visible cameras only where you have permission, and inform people being monitored as appropriate. Do not film private areas.
- Use safe chargers and ventilation. Stop using a phone that overheats or has a swollen or damaged battery. Smartphone cameras do not reliably provide night vision.
- Have the system checked and tested before relying on it for shop security.

## Test
From the server directory with dependencies installed:
```bash
python -m unittest -v test_server.py
```
The test simulates two cameras with generated JPEGs and checks authentication, independent feeds, motion snapshot creation, snapshot access restrictions and offline status.

## Next upgrades
Continuous video recording, foreground-service capture with visible notification, encrypted remote viewing, camera setup QR codes, local motion alerts, and a verified release APK can be added in an iteration.

## Vercel remote snapshot dashboard
The separate cloud deployment is in [cloud/](cloud/README.md). Configure private storage and credentials before using remote camera uploads; the original local server is unchanged.

## WebRTC live streaming
For direct real-time video and optional TURN relay, see [cloud/README-live.md](cloud/README-live.md).

## Android 2.0: background WebRTC live camera
Install the latest debug APK from GitHub Actions. On the camera phone, open Saketh CCTV, select its camera slot, enter its existing token, grant camera and notification permissions and press Start background camera while the app is visible. The ongoing foreground-service notification has a Stop control. Lock the screen only after starting. On your main phone, use Open live viewer and the viewer password. The original local/snapshot mode is still present. Live camera capture begins when a viewer connects, and stops when no viewer is connected. Standby checks for new viewers every minute after the initial pairing period. Standby requests count against Vercel Blob limits, so stop when not needed. No automatic capture after a reboot, force-stop or permission revocation. Android vendor power management and Doze may interrupt network or camera access; test on each device. Continuous remote sessions may need TURN. APK is debug-signed; uninstall an incompatible older debug APK if Android rejects the update.

## Android 2.1 troubleshooting
Camera mode uses a software WebRTC codec and checks for the first camera frame. Camera1 is the compatibility default, with Camera2 fallback if initial capture fails. If native background mode does not work, try Compatibility live camera (screen on) in the app. Open Copy diagnostics after a crash to copy local Android version, last startup stage and Java/system crash information without credentials. The compatibility camera needs its screen visible; it is not a background capture mode.
