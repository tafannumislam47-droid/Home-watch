# Home Watch

A transparent, consent-based Android camera preview starter app.

## Current version
- Camera preview starts only after the person holding this phone taps **Start camera**.
- Android's CAMERA permission is requested normally.
- A visible in-app **Stop camera** control ends the preview.
- No background camera access, hidden recording, remote streaming, or permission bypass.

## Build
Open this repository in Android Studio (recent version), allow Gradle sync, then run the `app` configuration on an Android phone.

## Safety and privacy
This starter project is intentionally local-only. Do not use it to watch anyone without their clear knowledge and permission. Any future device-to-device camera sharing must require a clear on-device approval for every session, a visible active-sharing indicator, secure authentication, and an easy stop button on the camera phone.
