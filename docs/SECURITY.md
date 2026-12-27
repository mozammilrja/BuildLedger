# Security

## Data at rest
- **Database:** SQLCipher 4 (`net.zetetic:sqlcipher-android`) through Room's `SupportOpenHelperFactory`.
  The key is 256 random bits (stored as 64 hex characters), generated on first launch by `DatabaseKeyProvider`.
- **Key protection:** the database key is encrypted with an AES-256-GCM key held in the Android Keystore (`KeystoreCipher`)
  and stored in `noBackupFilesDir`. The raw key is never written to disk.
- **The key derived from it** (2.1.1): SQLCipher makes the key of a file from that passphrase and the file's salt with 256,000 rounds of PBKDF2-HMAC-SHA512, again for each connection. The rounds protect short passwords; this
  one is 256 random bits. The app therefore works the same key out once and stores it next to the passphrase, wrapped by the same Keystore key (`db.derived.enc`). Whoever could read one could read the other, so nothing is weaker. The file
  itself is unchanged and still opens by the passphrase. A key is tried on the file before it is kept, belongs to one salt, and is worked out again when it is missing, damaged or of another file (`DatabaseKeyTest`).
- **A database that can't be opened is never deleted or changed.** The app says so and offers to try again or to restore a backup (`DatabaseKeyTest`, `RecordsUnreadable`).
- **Photos and documents** (from 1.1.0) are encrypted by the app with Google Tink's streaming AEAD (AES-256-GCM-HKDF, 4 KB segments, file name authenticated).
  The key is random, separate from the database key, and wrapped by the Android Keystore (`SecureFiles`). Changed, cut or swapped files are refused.
  - Viewers and PDF pages are decrypted in memory. Opening or sharing a file hands the chosen app a decrypting descriptor for that one file; no plain copy is written.
  - Files stored by 1.0.0 are converted at the first start. Each copy is compared before it replaces the original, and an interrupted run continues later.
  - Files are forced to disk before they count as saved. **1.0.0 doesn't do that: a power cut within seconds of saving can leave an empty photo.**
  - Not covered: a picture just taken or a bill being scanned exists as a plain temporary file in the app's cache until it is stored; restoring a backup unpacks into app-private
    storage and deletes each file as it is encrypted; an app you open a file in can keep a copy; root access to a running, unlocked phone reaches everything.
  - **1.0.0 does not encrypt photos and documents.**
- **Preferences** (DataStore) contain no secrets except the PIN hash.

## App lock (screen 255)
- Optional. When on, the app locks at launch, after returning from the background (configurable delay) and whenever the screen turns off.
- Unlock with BiometricPrompt (`BIOMETRIC_STRONG`) or the device credential (`DEVICE_CREDENTIAL`), or the optional app PIN.
- PIN: 4, 6 or 8 digits as the owner chooses (5 and 7 from earlier versions keep working), stored only as a salted PBKDF2-HMAC-SHA256 hash (120,000 iterations), compared in constant time. The number of digits is stored beside it, because the lock shows as many dots and opens with the last one. Neither is in any backup.
- Retry limits: 5 free attempts, then an escalating lockout (30 s doubling to a 30 min cap) that survives restarts and clock changes.
- Recovery: the device screen lock is always offered, so a forgotten PIN never locks the owner out of their own data.

### What keeps content from showing
| Surface | Protection | Test |
|---|---|---|
| Cold start | Content is hidden from the first frame, and no screen is loaded before the first unlock | `AppLockTest` (device) |
| Leaving and returning | In `onStop` every window of the process is hidden directly at view level (`AppLockShield`), so the first frame on return is already empty | `AppLockWindowsTest`; `AppLockTest` (device) |
| Dialogs, sheets, date picker, dropdowns | Hidden while locked, input kept; none can open while locked | `AppLockWindowsTest` |
| Navigation pop-ups (008, 009, 054, 055, 068, 085, 086, 103, 104) | `lockAwareDialog`; also when restored or opened while locked | `AppLockWindowsTest` |
| Report preview, photo and document viewers | Part of the main window, covered by the rows above. No in-app viewer opens a window of its own | `LockCoverageTest` |
| Notifications | Marked private: when the phone's lock screen is set to hide sensitive content it shows only "BuildLedger reminder" | hands-on check |
| Any future window | The build's tests fail if code opens a window outside the lock-aware components | `LockCoverageTest` |
| Screenshots, screen recording, recents | `FLAG_SECURE` from before the first frame while the lock is on; dialogs and sheets inherit it | `AppLockWindowsTest`; `AppLockTest` (device) |

A file you choose to open or share in another app is shown by that app, outside this lock.

### What is typed and not saved yet
So that a form is still there when Android closes the app in the background, Android keeps its entries in memory while the app is among the recent apps. They are not written to storage, leave with the screen, and are gone after the phone is
switched off. Passwords, PINs, recovery keys and the word that confirms "Reset Local Data" are never kept: they have to be typed again (`RestoredScreensTest` leaves only these out). With app lock on, a form that comes back stays hidden
until the app is unlocked.

## Portable backups (`.blbak`)
- Format: `BLBAK1` | format version | PBKDF2 iterations | 16-byte salt | 12-byte IV | AES-256-GCM ciphertext of a ZIP.
- Key: PBKDF2-HMAC-SHA256 (310,000 iterations) from a user recovery password (min. 8 characters). The device Keystore is
  not involved, so backups restore on any phone with the password.
- The ZIP holds `manifest.json` (schema version, app version, counts, SHA-256 of every entry), a plaintext SQLite export of
  the database (inside the encrypted container), preferences (minus lock secrets) and all attachments.
- **Restore (all or nothing):**
  1. Decrypt into app-private staging. GCM authenticates the whole file, so a wrong password or tampering fails here.
  2. Check every checksum, refuse unlisted files and newer schema versions, and run `PRAGMA integrity_check` and `foreign_key_check`.
  3. Re-encrypt with this device's key, confirm it opens, sync everything to disk, then write a journal and restart. The live data is untouched.
  4. On the next start, before Room or DataStore opens, `RestoreSwap` replaces the database, attachments **and settings file** as one unit.
  5. Before any screen opens, the restored database must answer a query. Only then is the previous data deleted.
  6. Any failure or process death puts records, files and settings back together. If even that is blocked (failing storage), the
     app shows only a retry screen, and the original stays complete.
  - `RestoreSwapTest` fails or kills the restore at every single disk step (also twice in a row, with a full disk, without
    working renames, and with a damaged journal) and checks that the result is entirely old or entirely new.
- Plaintext staging is removed at every start. Settings from a backup can't change this device's app lock, PIN or
  lockout state.

## Permissions
| Permission | Edition | For | Asked |
|---|---|---|---|
| Camera | both | Photos, bills | When first used |
| Notifications | both | Reminders, notices | When first used |
| Microphone (from 2.0.0) | both | Voice entry with `createOnDeviceSpeechRecognizer` only; off until switched on; not in amounts and passwords | At the first tap on a microphone |
| Biometrics, start after reboot, wake lock, foreground service | both | App lock, reminders, backups | Not asked by Android |
| Internet, network state | **google only** | The owner's own Drive | Not asked by Android |

## Signing
From 2.0.0 the app is signed with a new key and has its own package id (`DATA_MIGRATION.md`). The password of the first key is lost; there is no sign that anybody else has it.

## Other measures
- Cloud backup and device transfer are disabled (`data_extraction_rules.xml`).
- Exported files are shared only through `FileProvider` URIs with temporary read grants.
- Release builds use R8 minification and resource shrinking. Signing credentials are read from an untracked
  `release-keystore.properties`; none are in the repository.

## Verification of the packaged release APK (25/12/2026)
Inspected (1.0.0): `app/build/outputs/apk/release/app-release-unsigned.apk` (31,615,765 bytes) and the AAB, with
`scripts/inspect_release.py`, repeated for every release.

| Check | Result |
|---|---|
| INTERNET / ACCESS_NETWORK_STATE permission | **Absent.** Permissions: CAMERA, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, USE_BIOMETRIC, USE_FINGERPRINT, WAKE_LOCK, FOREGROUND_SERVICE (WorkManager), plus an app-private dynamic-receiver permission |
| Analytics / crash reporting SDKs | None. No Firebase Analytics, Crashlytics or ads classes or strings |
| Network endpoints in code | Only XML namespace URIs (OOXML, Android) and library error-message links. No app endpoints |
| ML Kit usage logger (Google data-transport) | The library is present (ML Kit references it). Its backend registry (`TransportBackendDiscovery`) is removed from the manifest, so events are dropped before being stored. The offline build could not transmit anyway (no INTERNET permission); in the google build (from 1.4.0) the removed registry is what prevents it. On-device confirmation is still pending: there should be no `com.google.android.datatransport.events` database under Verify's databases |
| `android:allowBackup` | false; `data_extraction_rules.xml` excludes every domain from cloud backup and device transfer |
| Debuggable | No (release) |
| Verification-only code | None. No `bl_route` / `bl_args` handling, no demo seeder or Sharma fixture strings, no debug-route log tag. The "Load demo project" label string remains but its UI is hidden (no loader is bound in release) |
| Exported components | MainActivity (launcher); BootReceiver (BOOT_COMPLETED: only reschedules alarms); WorkManager / ProfileInstaller / Diagnostics components, protected by system permissions (BIND_JOB_SERVICE, DUMP). FileProvider is not exported |
| FileProvider paths | Limited to the cache exports folder and attachments (see file_paths.xml) |
| Screenshots / recents | FLAG_SECURE while the app lock is on |
| Logs | No `Log.*` calls in release code paths (the audit). Debug-route logging exists only in the debug and verify source sets |
| Native code | arm64-v8a, armeabi-v7a only |

Fixed in this phase:
- PIN lockout can't be skipped by changing the clock (monotonic clock plus boot count).
- PBKDF2 runs off the main thread.
- The lock overlay keeps navigation state and blocks touches, back and accessibility.
- Restore extraction is capped (entry count and sizes) and checks paths against `canonicalPath + separator`.
- Partial backups are deleted on failure.
- CSV formula injection is neutralised in exports.
- CSV imports are read through a bounded stream (5 MB).
