# Backup and recovery

**Today:** Settings → Local Backup & Restore writes one `.blbak` file with all records, photos, documents and settings, encrypted with your recovery
password (PBKDF2-HMAC-SHA256, 310,000 rounds, AES-256-GCM). It can be restored on any phone with Android 10 or later. Nobody can open it without the
password, including the developer. App lock is not included.

- Restore checks the whole file first and changes everything or nothing, also if the app is killed.
- Files stay compatible: 1.1.0 restores backups from 1.0.0 and from older versions, and 1.0.0 can read backups from 1.1.0 as long as the database version is the same (7).
- Photos are decrypted into the backup's own encryption, because this phone's file key never leaves it.

**From 1.2.0:** Settings → Local Backup & Restore → *Recovery password and key*, then *Automatic backup*. A random master key locks every backup; it is itself locked twice, by the
password (PBKDF2-HMAC-SHA256, 600,000 rounds) and by a 160-bit recovery key. The content uses Google Tink's streaming AES-256-GCM in 1 MB pieces, so size is no problem and any change
or cut is noticed. On a new phone: install, choose the file, enter the password **or** the key. The new phone then continues with the same password and key. Changing them affects new
backups only.

**From 2.0.0:** after a restore the app compares what was counted in the backup with what it now has: records of every kind, sums, project totals, and the content of every file (Settings → Local Backup & Restore →
*Restore check*). It restores backups of every earlier version. The google edition can keep the same encrypted files in your own Drive (`SYNC_ARCHITECTURE.md`); that has not run against Google yet.

Without a backup, a lost phone means lost records.
