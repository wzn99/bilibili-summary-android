# Android project

This is an independent native Android app referencing ../bilibili-summary-assistant (0.24.8). Do not edit the original extension as part of app changes.

- Keep `core/Settings.java` as the single normalization boundary. Keys and cookies belong only in `Store`'s encrypted vault; exclude them from logs, summary records, exports, fixtures, and packages.
- Preserve subtitle-first/audio-fallback ordering, 540-second effective audio cap, chunk timestamp offsets, and existing-anchor-only summary validation.
- Propagate TaskToken through every request, download, poll, decode, and upload. Late UI callbacks must check token identity.
- Bilibili cookies go only to api.bilibili.com. Third-party Authorization comes from the matching provider settings. Do not enable automatic credential-carrying redirects or disable TLS verification.
- Use native Activity/View UI, with no JavaScript interface in the login WebView. Login stays on official HTTPS pages and captcha providers.
- Build gate: `gradlew assembleDebug testDebugUnitTest lintDebug` (JDK 17 / SDK 35); `scripts/build.ps1` also copies the APK into release/.
- Add focused core boundary tests for protocol, timing, parser, security, or lifecycle changes. Record limits and untested device behavior in docs/verification.md.
