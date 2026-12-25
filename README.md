# BuildLedger

**Every work. Every rupee.** A free, private app for people who build, renovate or look after their own house: workers, attendance, wages, contractors, payments,
materials, bills, photos, measurements and reports.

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
