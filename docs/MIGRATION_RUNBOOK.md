# Runbook: moving your real records to the new BuildLedger

A list to print or tick off. Your current BuildLedger is not changed, stopped or removed at any point. Both apps have the same name; "new" is the one whose icon is a B laid from bricks, one of them red, "old" the one with a grid of thin lines. Background and test results: `DATA_MIGRATION.md`.

You do the steps yourself on the phone, because they show your records and need your password. Nobody who helps you needs to see either.

## Before
- [ ] The new app is installed (2.1.4 or later) and you have tried it with a test house. **Everything in it is replaced** by your records.
- [ ] A computer or a USB drive for a second copy of the backup.

## 1. Note what is there (old app)
Which app holds your records? Open it, More → App Settings: the first line shows the version. Any version can be moved, from the first test build on. (Test builds before 1.0.0 have no App Settings yet, and "More" may close them; that harms
nothing.)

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
**No "App Settings" in your version?** Test builds before 1.0.0 have the backup page, but no menu entry for it. Connect the phone to a computer; this one command opens the page and changes nothing:
`adb shell "am start -n com.buildledger.app.debug/com.buildledger.app.MainActivity --es bl_route S254LocalBackupRestore --es bl_args '{}'"`

- [ ] More → App Settings → Local Backup & Restore → Create Encrypted Local Backup. In 1.2.0 with recovery set up it uses that password and key; otherwise choose a password and **save it in your password manager first**.
- [ ] It says "Backup saved: … project(s), … file(s)". The numbers fit your notes.
- [ ] Copy the `.blbak` file to the computer or drive. Both copies must give the same line: `sha256sum <file>`.
- [ ] Enter nothing new in the old app from here on.

## 3. Restore (new app)
- [ ] More → App Settings → Local Backup & Restore → Choose .blbak file → password.
- [ ] "Backup verified" shows the same numbers. This is the real test of the backup: every byte was decrypted and compared with its checksum, and the database checked. → Restart now.

A wrong password or a damaged file says so and changes nothing.

## 4. Compare
- [ ] **Restore check** opens by itself and says "Everything arrived". All lines say "Same".
- [ ] "Photos and documents" says that every file was read back.
- [ ] The five figures of every project are the ones in your table, to the paisa.
- [ ] Last payment, two or three photos, one bill, one report. Theme and units.
- [ ] **Work → attendance reports → Wages to pay.** Your payments to labourers and mistris were recorded without choosing the worker, so it says "… not counted for anybody". Tap it: one tap for each payment, or one for all that are clear. Then what remains is right for everybody. No total changes, and you can do it later.
- [ ] Reminders are listed. In the old app, switch reminders off, or you get each one twice.

**Any difference: stop.** Keep working in the old app. Nothing is lost; the backup and the old app are complete.

## 5. Make the new app safe
- [ ] Recovery password and key: written down, not on the phone.
- [ ] Automatic backup on, into a folder that is copied elsewhere.
- [ ] A first backup with the new app.
- [ ] App lock on.

## 6. Afterwards
Both apps stay installed. Use only the new one. Removing the old app is your decision, weeks later, when you have worked with the new one and have a backup made by it. No script here does it for you.

| | |
|---|---|
| Date | |
| Restore check | |
| Confirmed | |
