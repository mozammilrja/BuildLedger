<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="BuildLedger app icon" width="160" height="160" />

<h1>BuildLedger</h1>
<h3>Every work. Every rupee.</h3>

<a href="https://github.com/mozammilrja/BuildLedger/releases/latest"><img src="https://img.shields.io/github/v/release/mozammilrja/BuildLedger?style=for-the-badge&labelColor=0d1117" alt="Latest release" /></a>
<a href="https://github.com/mozammilrja/BuildLedger/releases"><img src="https://img.shields.io/github/downloads/mozammilrja/BuildLedger/total?style=for-the-badge&labelColor=0d1117" alt="Downloads" /></a>
<a href="#download-now"><img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=0d1117" alt="Android 10 or later" /></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--or--later-E32636?style=for-the-badge&labelColor=0d1117" alt="Licence: GPL-3.0-or-later" /></a>
<a href="docs/PRIVACY.md"><img src="https://img.shields.io/badge/Works-offline-444444?style=for-the-badge&labelColor=0d1117" alt="Works offline" /></a>

</div>

A free, private app for people who build, renovate or look after their own house: workers, attendance, wages, contractors, payments,
materials, bills, photos, measurements and reports.

<div align="center">

<h1>Screenshots</h1>

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Home with project totals, dark theme" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Work accounts" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Payment PDF: days, payments and what remains, for one worker or for all" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Monthly attendance" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Calculators" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="Tiles: labour, mistri, material, how far it is and the final cost" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" alt="Home with project totals, light theme" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" alt="Wages: what remains to be paid to each labourer and mistri" width="30%" />
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" alt="Plan and budget" width="30%" />

<sub>Sample data. Screenshots of BuildLedger 2.1.</sub>

</div>

<div align="center">
<h1>Features</h1>
</div>

- Works completely offline. No account, no ads, no tracking, no subscription, **no internet permission** (offline build).
- Optional, in a separate build: encrypted backup and sync between your phones through your own Google Drive.
- Records, photos and documents are encrypted on your phone. Backups are encrypted with your own recovery password and key.
- Every worker with days, wage rate, payments and what remains to be paid, on the screen and as a PDF to download or share, for one of them or for all. Any kind of worker, from tile mistri to plumber or a name you type.
- Every kind of work on one page, for example tiles, or your own such as putty: labour, mistri, material, how far it is, and the final cost. All the tiles in the house, floor and walls.
- From the first plan to the handover: stages, budget, loans, quotations, rooms, inspections, warranties.
- Every size of display: small phones, foldables, tablets, portrait and landscape. Simple Mode, large text, high contrast, optional voice entry that never leaves the phone.
- 50 construction calculators, bill scanning on the phone, CSV import, PDF and Excel reports.
- Money is exact to the paisa. An overpayment to one contractor is never quietly set against another's dues.

<div align="center">

<h1><a id="download-now"></a>Download now</h1>

<h3>Android</h3>
<p><sub>Android 10+ · ARM phones · English · about 30 MB</sub></p>

<a href="https://github.com/mozammilrja/BuildLedger/releases/download/v2.1.4/buildledger-2.1.4-11.apk"><img src="https://img.shields.io/badge/Download_for_Android-APK_2.1.4-E32636?style=for-the-badge&logo=android&logoColor=white&labelColor=0d1117" alt="Download BuildLedger 2.1.4 for Android (APK)" height="48" /></a>

<p><sub><a href="https://github.com/mozammilrja/BuildLedger/releases/tag/v2.1.4">Release notes and checksum</a> · <a href="https://github.com/mozammilrja/BuildLedger/releases">All versions</a></sub></p>

</div>

**How to install**
1. Tap the button above on your phone, then open the downloaded file.
2. If asked, allow **Install unknown apps** for your browser, then tap **Install**. Turn it off again afterwards.
3. Play Protect may warn about an app it doesn't know.

It can't update a 1.x version, but installs next to it. The new icon is a B laid from bricks, one of them red; the old one is a grid of thin lines. `docs/DATA_MIGRATION.md` shows how to move your records.

### Automatic updates

BuildLedger has no internet permission, so it can't look for new versions itself. [Obtainium](https://github.com/ImranR98/Obtainium) does that for you. It is free and open source, watches this page, tells you when there is a new version and installs it over the old one. Your records stay.

1. Install Obtainium from [its page](https://github.com/ImranR98/Obtainium/releases/latest) or from F-Droid.
2. On the phone, open this link: **[Add BuildLedger to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.buildledger.home%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmozammilrja%2FBuildLedger%22%2C%22author%22%3A%22mozammilrja%22%2C%22name%22%3A%22BuildLedger%22%7D)**
3. Install BuildLedger there, or press "Update" if you have it already.

## State
In development. What works, what doesn't and what was tested: `docs/FEATURE_MATRIX.md`. Known limits: `docs/KNOWN_LIMITATIONS.md`. Plan: `docs/ROADMAP.md`.

## Build
JDK 21 and the Android SDK (platform 37). `./gradlew :app:assembleOfflineVerify` builds a test app with sample data, installed next to any other version. See `BUILDING.md`.

## Licence
GPL-3.0-or-later with a permission for Google's ML Kit (`LICENSE`, `COPYING-EXCEPTION.md`). Other people's work in this app: `THIRD_PARTY_NOTICES.md`.

BuildLedger gives estimates and keeps records. It doesn't replace an engineer, an accountant or the local building rules.
