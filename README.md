# Home Watch

A transparent Android camera-preview starter app.

## Included
- Camera permission is requested through Android's normal permission dialog.
- Android normally remembers the camera permission between launches unless the user revokes it or the app is reinstalled.
- Camera preview starts only after the user taps **Start camera**.
- Visible **CAMERA ON** status and an easy **Stop camera** button.
- Switch between front and back cameras.
- No recording, background camera access, remote streaming, or permission bypass.

## Build
Open this repository in Android Studio, allow Gradle sync, then run the `app` configuration on an Android phone. GitHub Actions also builds a debug APK on pushes to `main`.

## Not included yet
QR pairing and live viewing from a second phone are not implemented in this version. Any future remote camera sharing must require clear knowledge and consent, an obvious active-sharing indicator, secure pairing, and an easy stop control on the camera phone.

## Privacy
Use the camera only with the knowledge and permission of people who may be in view.
