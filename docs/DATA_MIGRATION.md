# Moving from 1.x to the new BuildLedger

A list to tick off, with a table for your figures: `MIGRATION_RUNBOOK.md`.

From 2.0.0 on (the first public version is 2.1.3) BuildLedger is signed with a **new key**, because the password of the old one is lost. Android never lets an app with another key update an installed one. So it is a separate app with its own id: it installs **beside** your current app, and you carry your records over once, with an encrypted backup. Nothing in this guide changes or removes the old app.

**Both are called BuildLedger. The icon tells them apart:** the new one is a B laid from bricks, one of them red; the old one is a grid of thin lines.

| App on the phone | Icon | Package | Can make the backup? |
|---|---|---|---|
| A test build made from the source before 1.3.0 | Grid of lines | `com.buildledger.app.debug` | Yes, also the earliest ones |
| 1.0.0, 1.1.0, 1.2.0 | Grid of lines | `com.buildledger.app` | Yes |
| **2.0.0 and later** (called "BuildLedger 2" until 2.1.3) | **B of bricks** | `com.buildledger.home` | restores all of them |

**Never uninstall the old app or clear its data during these steps.** Uninstalling deletes its records.

## 1. In the old app
1. For each project, write down the five figures on the home screen (cost, paid, dues, unverified overpayment, net difference).
2. More → App Settings → Local Backup & Restore → Create Encrypted Local Backup. (A test build without App Settings: `MIGRATION_RUNBOOK.md`, step 2.) Choose a password you will not lose. Nobody can recover it.
3. Copy the `.blbak` file to a second place, such as a computer or USB drive.
4. From now on enter nothing new in the old app until you have finished step 3 below.

1.0.0 and 1.1.0 can't write a backup larger than about 130 MB. If "Backup failed" appears, stop and ask; don't delete photos.

## 2. In the new app
1. Install the APK. Both icons are there now.
2. Skip the introduction → Restore Local Backup (or More → App Settings → Local Backup & Restore) → choose the file → enter the password → Restart now.
3. Nothing is replaced before the whole file was checked: encryption, a checksum of the database, settings and every photo, the database's structure and links. A wrong password or a damaged
   file changes nothing.

## 3. The restore check
The new app then opens **Restore check** by itself. It shows, side by side, what was counted in the backup and what is in the app: projects, workers, contractors, attendance, payments, expenses,
contracts, materials, measurements, documents, diary, all other records, and stored files; the sum of all payments, expenses and contracts; and the five figures of each project. It reads every photo and
document back and compares its content.

- **Everything arrived:** compare the five figures with the old app or your notes, open a few photos and one report, check theme and units.
- **Something is different:** keep the old app and the backup, don't work in the new one, and report the marked line.

You find the screen again under Settings → Local Backup & Restore.

App lock is not in a backup: switch it on again. Set up "Recovery password and key" and automatic backups in the new app, and make a first backup there.

## 4. Afterwards
Enter new records only in the new app. Keep the old app for some weeks. Removing it is your decision, and only yours. All later versions use the new key and install over this one, keeping the data.

## How this was tested (synthetic data only)
| Test | Result |
|---|---|
| Backups written by the real code of 1.0.0, 1.1.0 and 1.2.0, with rows in every table, three files and changed settings, restored into 2.0.0 | every cell of every table, all totals per project and account, the content of the files and the settings the same (`OldBackupsTest`) |
| The backup of 1.2.0 with the recovery key instead of the password | the same |
| Backups of two builds from before 1.0.0 (database versions 3 and 4), made by those builds | all records, files and totals, the exact Sharma figures |
| Wrong password, one changed byte, cut-off file | refused, nothing changed |
| **The signed 1.2.0 APK beside the signed 2.0.0 APK on the emulator, through the screens** | both run side by side; 271 records and 3 files the same; Sharma Residence ₹2,81,835 / ₹2,63,800 / ₹25,085 / ₹7,050 / ₹18,035 in both; the old app unchanged |

Not done yet: a move with real records on a phone.
