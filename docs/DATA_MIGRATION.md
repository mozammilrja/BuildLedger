# Moving your records into the production app

Your current app is `com.buildledger.app.debug`. The production app is `com.buildledger.app`. Android treats them as two
separate apps: they install side by side, can't read each other's data, and installing one never changes the other.
**Don't uninstall the old app or clear its data** at any point in these steps.

## 1. Back up in the old app
1. Write down the five dashboard figures of each project (cost, paid, dues, unverified overpayment, net difference) and the
   number of workers, payments and photos. These are what you compare at the end.
2. Settings → Local Backup & Restore → Create Encrypted Local Backup. Use a recovery password you will not lose; it can't be recovered.
3. Copy the `.blbak` file to a second place (computer or USB). Check that both copies are identical, on the computer:
   `sha256sum first-copy.blbak second-copy.blbak`

If the old app is older than this release candidate, don't update it first. Backups from older versions restore into newer ones: a backup made by the
app as it was on 24/12/2026 (database version 3, commit `9c7a4ef`) was restored into the production app on the emulator with the exact Sharma figures. It held no photos.

> **Use this release candidate (code `cca9263`) or later for the restore.** Earlier builds, including your current app, can create
> backups but could not restore them (`FUNCTIONAL_AUDIT.md`). Keep your current app installed until you have checked the restored data.

## 2. Restore in the production app
1. Install the signed production APK (`RELEASE_SIGNING.md`) and finish the short onboarding.
2. Settings → Local Backup & Restore → choose the `.blbak` file and enter the password.
3. Before anything is imported, the app checks the whole file: the encryption's own integrity tag, a SHA-256 checksum for the
   database, settings and every attachment, the database's structure and its links between records. If any check fails, it says
   so and changes nothing.
4. The app restarts and swaps everything in at once. If that can't be completed, records, files and settings all stay as they were, and the backup screen says why.

App lock is not part of a backup. Turn it on again in the new app.

## 3. Check before you rely on it
- The five figures of every project match what you wrote down, to the paisa.
- The numbers of workers, payments and photos match; open a few photos, bills and one PDF report.
- Reminders are listed, and the theme and units are as you had them.
- Create a new backup in the production app.

Enter new records only in the production app from here on, so the two don't drift apart.

## 4. The old app
Keep it installed for at least a few weeks of normal use. Whether to remove it is your decision; nothing in this project does it for you.
