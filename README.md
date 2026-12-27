# Home Watch

A transparent Android camera-sharing app starter with QR pairing and WebRTC live video.

## Current app features
- Android's normal camera permission flow; permission is requested when the camera owner chooses to start sharing.
- Start sharing this phone's camera creates a one-use, 30-minute pairing code and QR code.
- The second phone can scan the QR code or enter the 12-character code manually.
- WebRTC peer-to-peer video with a visible CAMERA ON status and a Stop sharing control.
- The viewer does not need camera permission when entering the code manually; QR scanning is handled by Google Play services.
- No recording, hidden camera activation, permission bypass, or background camera service. Keep the camera phone's screen open while sharing.

## Supabase
- Project region: Mumbai (ap-south-1).
- watch_sessions and watch_signals use Row Level Security and have no direct public table access.
- The watch-signal Edge Function issues random pairing/session tokens and stores only token hashes.
- The Android app contains only the Supabase publishable key. Never add a Supabase secret/service-role key to Android or GitHub.

## Build
Open the repository in Android Studio, sync Gradle, and run the app configuration on an Android device. GitHub Actions is configured to build and upload a debug APK on pushes to main.

## Important connection limitation
This build uses a public STUN server for WebRTC. Direct video may work across many networks, but some mobile carriers, Wi-Fi routers, or strict NATs require a TURN relay. TURN hosting can add cost, so reliable connectivity across every network has not been guaranteed or tested yet.

## Privacy and consent
Only share a camera you own or are authorized to operate. The camera phone must be unlocked, its owner must explicitly tap Start sharing, and the active camera status remains visible. Tap Stop sharing to end the session. Do not use this app to watch people without their knowledge and permission.