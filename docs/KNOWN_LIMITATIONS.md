# Known limitations: BuildLedger 1.0.0

## Encryption
| Data | Encrypted by BuildLedger? | Protection |
|---|---|---|
| Records (the database) | Yes, SQLCipher; key held by the Android Keystore | |
| Backup files (`.blbak`), including photos and documents | Yes, AES-256-GCM with your recovery password | Only as strong as the password. It can't be recovered |
| **Photos and documents on the phone** | **No in 1.0.0**, yes from 1.1.0 | Android's storage encryption and app sandbox. Someone with root access to an unlocked phone could read them |
| Reports, CSV and JSON you export or share | No | None: they are plain copies |

## Reminders
- They can arrive some minutes late. The app doesn't ask for Android's exact-alarm permission.
- **A one-time reminder that falls due while the phone is switched off is not shown afterwards.** Repeating ones continue with the next date.
- Force-stopping the app stops reminders until it is opened again. Battery limits of the phone may delay them.

## Other
- A file opened in another app is outside the app lock.
- **1.0.0 only: if the phone loses power within seconds of saving a photo or document, that file can be empty.** Fixed in 1.1.0.
- **1.0.0 and 1.1.0: a backup larger than about 130 MB fails** ("Backup failed"), and after making any backup the app should be closed and opened again, because screens may
  show old figures or the app may crash. Both fixed in 1.2.0.
- Automatic backups stay on the phone unless the chosen folder is on an SD card or copied elsewhere. Android decides the exact time.
- Restoring a backup replaces everything in the app. It is tested against the app being killed, not against a sudden power loss.
- Bill scanning can misread, above all handwriting. Check every field before saving.
- Calculators give estimates for planning, not structural approvals.
- One copy of the data exists: on this phone. Without backups, a lost phone means lost records.

## Not yet proven on a phone
Tested on an Android 16 emulator only. `PHONE_CHECKLIST.md` lists what is left: Android 17, fingerprint, camera, speed, battery, reminders and Nothing OS.
