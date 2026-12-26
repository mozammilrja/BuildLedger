# Runbook: moving your real records to BuildLedger 2

**Status: waiting for your approval ("Start the migration").** Your current BuildLedger is not changed, stopped or removed at any point. Background and test results: `DATA_MIGRATION.md`.

You do the steps on the phone, because they show your records and need your password. Claude doesn't look at your records, doesn't take pictures and never asks for the password.

## Before
- [ ] Parts A and B of `DEVICE_TEST_CHECKLIST.md` passed.
- [ ] BuildLedger 2 is installed. "Phone test" and everything in it may be replaced.
- [ ] A computer or a USB drive for a second copy of the backup.

## 1. Note what is there (old app)
Which one holds your records? Open it, More → App Settings: the first line shows the version.

| | Project 1 | Project 2 | Project 3 |
|---|---|---|---|
| Name | | | |
| Total recorded cost | | | |
| Total paid | | | |
| Dues | | | |
| Unverified overpayment | | | |
| Net difference | | | |

Workers: ____  Photos and documents: ____  Last payment (date, amount): ____________

## 2. Make the backup (old app)
- [ ] More → App Settings → Local Backup & Restore → Create Encrypted Local Backup. In 1.2.0 with recovery set up it uses that password and key; otherwise choose a password and **save it in your password manager first**.
- [ ] It says "Backup saved: … project(s), … file(s)". The numbers fit your notes.
- [ ] Copy the `.blbak` file to the computer or drive. Both copies must give the same line: `sha256sum <file>`.
- [ ] Enter nothing new in the old app from here on.

## 3. Restore (BuildLedger 2)
- [ ] More → App Settings → Local Backup & Restore → Choose .blbak file → password.
- [ ] "Backup verified" shows the same numbers. This is the real test of the backup: every byte was decrypted and compared with its checksum, and the database checked. → Restart now.

A wrong password or a damaged file says so and changes nothing.

## 4. Compare
- [ ] **Restore check** opens by itself and says "Everything arrived". All lines say "Same".
- [ ] "Photos and documents" says that every file was read back.
- [ ] The five figures of every project are the ones in your table, to the paisa.
- [ ] Last payment, two or three photos, one bill, one report. Theme and units.
- [ ] Reminders are listed. In the old app, switch reminders off, or you get each one twice.

**Any difference: stop.** Keep working in the old app. Nothing is lost; the backup and the old app are complete.

## 5. Make the new app safe
- [ ] Recovery password and key: written down, not on the phone.
- [ ] Automatic backup on, into a folder that is copied elsewhere.
- [ ] A first backup with BuildLedger 2.
- [ ] App lock on.

## 6. Afterwards
Both apps stay installed. Use only BuildLedger 2. When you are sure, say **"The migration is confirmed"**. Even then, removing the old app is something you do yourself; no script here can.

| | |
|---|---|
| Date | |
| Restore check | |
| Confirmed by the owner | |
