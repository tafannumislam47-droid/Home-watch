# Home Watch

A transparent Android camera-preview starter app.

## Current app status
- Camera permission is requested through Android's normal permission dialog.
- Android normally remembers the camera permission between launches unless the user revokes it or the app is reinstalled.
- Camera preview starts only after the user taps **Start camera**.
- Visible **CAMERA ON** status and an easy **Stop camera** button.
- Switch between front and back cameras.
- No recording, background camera access, remote streaming, or permission bypass.

## Supabase groundwork
The repository now includes a secure-by-default database schema foundation in `supabase/migrations/` and setup notes in `supabase/README.md`. The schema enables Row Level Security and intentionally exposes no public table policies. **Remote QR pairing and live viewing are not implemented yet.** Secure RPC functions, Android Supabase configuration, and WebRTC signalling/media integration still need to be built and tested. Do not add a Supabase `service_role` key to the app or repository.

## Build
Open this repository in Android Studio, allow Gradle sync, then run the `app` configuration on an Android phone. GitHub Actions also builds a debug APK on pushes to `main`.

## Privacy
Any future remote camera sharing must require clear knowledge and consent, an explicit **Start sharing** action on the camera phone, an obvious active-sharing indicator, secure pairing, and an easy **Stop sharing** control. It must not activate the camera secretly or bypass Android permissions. Use the camera only with the knowledge and permission of people who may be in view.
