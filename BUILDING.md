# Building

1. JDK 21, Android SDK with platform 37 and build tools 37.
2. `./gradlew :app:assembleOfflineVerify` — test app with sample data (`com.buildledger.app.verify`).
3. `./gradlew :app:assembleOfflineRelease` — production app, unsigned.

Tests: `./gradlew test testDebugUnitTest testOfflineVerifyUnitTest`, and on an emulator (never on a phone with real records) `./gradlew :core:database:connectedDebugAndroidTest`
and `:app:connectedVerifyAndroidTest`.

Gradle and an emulator together need about 12 GB of memory. With less, run one at a time.
