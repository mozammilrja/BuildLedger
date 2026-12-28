# Known limitations: BuildLedger 2.1.7

## Not proven yet
- **On a phone only in part.** On a Nothing Phone (2a) with Android 17 the app is installed, starts in 0.4 s, all screens were opened in both themes, and all of the app's own tests passed (27/12/2026). On other phones only the emulator has been used, with Android 10, 11, 12 and 16. Fingerprint, camera with paper, speech, TalkBack by ear and reminders over hours are still to be tried by hand.
- **Google edition: sign-in, Drive backup, restore and sync have only run against a stand-in for Google's servers.** Not for real records until tested with a real account.

## Moving from 1.x
- An installed 1.x can't be updated: from 2.0.0 on BuildLedger is a separate app with the same name. The new icon is a B laid from bricks, one of them red, the old one a grid of thin lines. Records move once, by backup (`DATA_MIGRATION.md`). App lock has to be set again.
- 1.0.0 and 1.1.0 can't write a backup larger than about 130 MB.
- Older versions recorded wages without choosing the worker. After moving, "Who got this money?" lists these payments; until they are given to somebody, what remains for the workers is too high. The app says so wherever it matters.

## Protection of your data
- Records, photos, documents and backups are encrypted. **Reports, CSV and JSON you export or share are plain copies.**
- A backup is only as safe as its password. Password and recovery key can't be recovered by anyone.
- A file opened in another app is outside the app lock.
- Restoring replaces everything in the app. It is tested against the app being killed at any moment, not against a sudden power loss.
- One copy of the data exists: on this phone. Without backups, a lost phone means lost records. Automatic backups stay on the phone unless the folder is on an SD card or copied elsewhere.

## Voice entry
- Off until switched on. Needs Android 12 and a phone with on-device speech recognition; which languages it understands, and whether they have to be downloaded in Android's settings first, depends on the phone.
- It listens in English only, in the kind your phone has installed (Indian, British, American or another).
- Not in fields for amounts, numbers and passwords, on purpose: a misheard figure would be worse than typing.
- Real speech was not tested, only a stand-in. Check every text.

## Sync between phones (Google edition)
- The same record changed on two phones is a question for you, never decided silently.
- If two phones enter a **different** offer for the same work and both are accepted, both count. The quotation screen warns about it.
- A newly joined phone reads all sets of changes from the start.

## When Android closes the app in the background
- What you typed into a form is there again. A small window that only asks something ("Delete?", "Save anyway?") is closed; nothing happens until you ask again. **Passwords and PINs are never kept** and have to be typed again.
- A long list begins at the top again.
- Force-stopping the app, or swiping it out of the recent apps, ends the entry you were in, as in any app. Saved records are not affected.

## Work by category
- What is still to come is an estimate from what was spent so far. **Material you still have to buy isn't in it,** apart from tiles for rooms that are planned in the list.
- Material counts for a kind of work once its use is recorded. What was bought without naming a work, as in all older versions, is in the store until you take it out for one.
- Which rooms may need wall tiles is guessed from their names (kitchen, bath, toilet …). It is only a reminder.

## Payment PDF
- It lists what was recorded, no more. Wages that were paid without saying to whom are in nobody's PDF; the one for all workers lists them apart.
- "Remaining" is for each work on its own. Somebody who was paid ahead on one work and still gets money for another sees both amounts, not the difference.
- Each download is a new file in the phone's Downloads. BuildLedger doesn't change or delete it when the records change.

## Other
- Reminders can arrive some minutes late. **A one-time reminder that falls due while the phone is switched off is not shown afterwards.** Force-stopping the app stops reminders until it is opened again.
- Bill scanning can misread, above all handwriting. Check every field.
- Calculators, room quantities and the rough house cost are for planning, not structural approval.
- Bill scanning uses Google's ML Kit, which is not open source. It works without Google services and without internet, but it rules out F-Droid.
- English only.
