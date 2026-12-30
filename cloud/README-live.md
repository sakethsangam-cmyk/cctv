# Real-time WebRTC camera mode

This is a separate browser-based live mode. The original Android APK, local Python server and cloud snapshots remain available. It uses the existing production viewer password and per-camera tokens, and stores only offers/answers in the existing private Blob store. No video frames or audio are stored by live mode.

## Quick start
1. Open the deployed HTTPS website on each Android phone, choose **Phone camera**, select its slot, enter the matching camera token, and press **Start camera**. Allow camera access, keep the page visible, and pair within two minutes. The page can be added to the phone's home screen using the browser menu.
2. Open **Live viewer** on the main phone or computer. Sign in with the existing viewer password and press **Connect live** for the corresponding camera.
3. The connection uses encrypted WebRTC; video is negotiated at a preferred 640×480 and up to 30 FPS, but actual resolution, FPS and delay depend on devices and networks. There is no microphone permission. Stop the camera when not needed.
4. One viewer session per camera. To reconnect after a disconnection or viewer reload, stop/start the camera page and reconnect the viewer. Pairing offers expire after three minutes and idle camera pairing stops after two minutes.

## Remote connectivity (important)
STUN-assisted direct connections work on many networks; a TURN relay is needed when direct connectivity fails because of NAT, CGNAT, restrictive firewalls, or blocked UDP. This project does not provision a TURN relay automatically; there is no guaranteed connection from arbitrary networks until an appropriate relay is configured and tested.

To configure an authorized coturn-compatible TURN REST server, add the following *production-only* Vercel variables (never commit the shared secret):
- CCTV_TURN_URLS: comma-separated TURN URIs (for example, turn:your-relay.example:3478?transport=udp, turns:your-relay.example:5349?transport=tcp).
- CCTV_TURN_SHARED_SECRET: sensitive server-side shared secret used by coturn's time-limited REST authentication.
- CCTV_STUN_URLS: optional comma-separated STUN URIs (default is Google's public STUN endpoint).

Use a trusted provider, ensure the TURN server is properly secured, and review data transfer costs. The server issues temporary TURN credentials with a one-hour lifetime; long sessions may need a new connection. Redeploy after setting variables. A TURN server needs public network reachability and is not hosted by the Vercel dashboard itself.

## Usage and privacy
The viewer sends encrypted WebRTC media peer-to-peer or via a configured TURN relay, with no video routed through Vercel Functions. The signaling API uses short-lived pairing sessions with a bounded poll window; only two small signaling blobs per camera are overwritten. Expired signaling objects are ignored, not deleted automatically; the store is private. Do not share credentials. Stop unused sessions. Google STUN or a configured relay receives network metadata, and a relay may charge for bandwidth. Hobby plan is for personal/noncommercial testing; use the local mode or a suitable production hosting plan for continuous business monitoring.

## Tests
- `node --test test/api.test.mjs` from cloud/
- The GitHub Actions workflow runs a browser smoke test with a simulated camera and verifies actual video frames over WebRTC. The fake camera and local test signaling store exist only in test code.
- Real phone/browser, NAT and relay testing is required before relying on the application for security.

## Native Android background mode
Version 2.0 adds native WebRTC capture to the Android app with a visible camera foreground service, a Stop notification action, stand-by pairing, and in-app viewer. Start the service manually while the app is visible. It can continue a stream with the screen locked; actual behavior depends on device and Android power management. No automatic start after reboot. While idle the camera is off, but the service polls signaling (after the initial window, once per minute per phone). This can exhaust the shared Hobby free quota; stop the service when not needed.
