# Live streaming upgrade
For continuous WebRTC live video, see [the live streaming setup guide](README-live.md). The original snapshot mode remains available below.

# Saketh CCTV cloud dashboard (Vercel)

This separate deployment uses serverless HTTPS requests and a private Blob store, not the original local Python server. It stores only the latest JPEG snapshot from each camera, not continuous recordings or motion history.

## Enable remote snapshots
1. Deploy this folder using Vercel (root directory: cloud).
2. Create a **private** Vercel Blob store and connect it to this project. Review the plan/usage and possible charges in Vercel before creating it. No public Blob store is supported.
3. In Vercel Project Settings > Environment Variables, set three distinct strong random secrets of at least 24 characters: CCTV_VIEWER_PASSWORD, CCTV_CAMERA1_TOKEN, CCTV_CAMERA2_TOKEN. Store them as sensitive variables for Production. Never commit them to GitHub. The Blob integration must provide BLOB_READ_WRITE_TOKEN or BLOB_STORE_ID.
4. Redeploy production after setting the variables. The dashboard should report Cloud configured.
5. Install the updated Android APK (build from main after this change) on each device. Enter the production HTTPS origin (no trailing path), select the camera slot, and enter its matching token. HTTPS mode uploads roughly once every 30 seconds; the local HTTP mode remains unchanged. Keep the camera app visibly open.
6. Open the dashboard on your viewer device and enter CCTV_VIEWER_PASSWORD. Refresh to retrieve the latest snapshots.

The app denies all image reads and writes until cloud credentials and storage are configured. Do not use any capture in private areas or without permission. This is a prototype: private Blob operations, data transfer, and Vercel function invocations may count against plan usage. This mode is for intermittent remote snapshots, not 24/7 video. Stop the phones when not needed. Check real camera connectivity and authentication before relying on the system.

Local monitoring remains available using the original Python server and is preferred for continuous monitoring.
