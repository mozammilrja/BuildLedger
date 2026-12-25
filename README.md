<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="BuildLedger app icon" width="160" height="160" />

<h1>BuildLedger</h1>
<h3>Every work. Every rupee.</h3>

<a href="BUILDING.md"><img src="https://img.shields.io/badge/Android-12%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=0d1117" alt="Android 12 or later" /></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--or--later-E32636?style=for-the-badge&labelColor=0d1117" alt="Licence: GPL-3.0-or-later" /></a>
<a href="docs/PRIVACY.md"><img src="https://img.shields.io/badge/Works-offline-444444?style=for-the-badge&labelColor=0d1117" alt="Works offline" /></a>

</div>

A free, private app for people who build, renovate or look after their own house: workers, attendance, wages, contractors, payments,
materials, bills, photos, measurements and reports.

<div align="center">

<h2>Screenshots</h2>

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Home with project totals, dark theme" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Work accounts" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Ledger" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Monthly attendance" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Calculators" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="Slab concrete calculator" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" alt="Home with project totals, light theme" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" alt="Plan and budget" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" alt="Reports" width="30%" />

<sub>Sample data from the demo project.</sub>

</div>

## Features

- Works completely offline. No account, no ads, no tracking, no subscription, **no internet permission** (offline build).
- Optional, in a separate build: encrypted backup and sync between your phones through your own Google Drive.
- Records, photos and documents are encrypted on your phone. Backups are encrypted with your own recovery password and key.
- 50 construction calculators, bill scanning on the phone, CSV import, PDF and Excel reports.
- Money is exact to the paisa. An overpayment to one contractor is never quietly set against another's dues.

Android 12 or later. English.

## State
In development. What works, what doesn't and what was tested: `docs/FEATURE_MATRIX.md`. Known limits: `docs/KNOWN_LIMITATIONS.md`. Plan: `docs/ROADMAP.md`.

## Build
JDK 21 and the Android SDK (platform 37). `./gradlew :app:assembleOfflineVerify` builds a test app with sample data, installed next to any other version. See `BUILDING.md`.

## Licence
GPL-3.0-or-later with a permission for Google's ML Kit (`LICENSE`, `COPYING-EXCEPTION.md`). Other people's work in this app: `THIRD_PARTY_NOTICES.md`.

BuildLedger gives estimates and keeps records. It doesn't replace an engineer, an accountant or the local building rules.
