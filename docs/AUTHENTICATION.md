# Authentication: Google directly, or Firebase?

Reviewed 26/12/2026 against Google's current documentation (sources below). **Decision: Google directly, no Firebase.** BuildLedger stays usable without any account.

## What an account is for here
One thing: reaching the owner's own Google Drive folder for encrypted backups and sync. There is no BuildLedger server, so nobody needs to be "logged in" anywhere else. The records are
protected by the recovery password and key, which neither Google nor the developer has.

| | Google directly (chosen, built) | Firebase Authentication, free Spark plan |
|---|---|---|
| Cost | None. No billing account | None up to 50,000 active users a month. No billing account |
| Sign-in with Google | Yes (Credential Manager) | Yes, on top of the same Google sign-in |
| E-mail and password | No | Yes; 1,000 address checks and 150 password resets a day |
| SMS codes | No | Only on the paid Blaze plan: ruled out |
| Who keeps a list of users | **Nobody** | **The developer:** e-mail addresses, password hashes, IP addresses, in the USA. The developer becomes responsible for them by law, and for deleting them |
| Gives access to Drive | Yes, by a separate permission | **No.** The separate Google permission is needed all the same |
| Extra code in the app | None | Firebase libraries, a configuration file, more network traffic |
| Works if the developer stops | Yes | No: the project has to be kept |

Firebase would add a user directory and take nothing away. An e-mail login without a server has nothing behind it: there would be no place for that user's backups. If BuildLedger ever gets
storage other than Drive, this decision should be looked at again; `CloudAccount` and `CloudStore` in `core/backup` are the places where another provider would plug in.

## How it is built
1. **Continue offline, without registration:** the normal way. The Offline edition contains no sign-in code and has no internet permission.
2. **Sign-in** (Google edition, optional): Credential Manager tells the app which account it is. Nothing more is granted by it.
3. **Drive permission, separately:** asked only when backup or sync is switched on. One scope, `drive.appdata`: a hidden folder for this app. Google calls this scope non-sensitive. It can't see other files.
4. Google keeps the tokens; the app stores none. Disconnecting takes the permission back on this phone. The records stay.

No analytics, no tracking, no developer server, no SMS.

## Cost, now and later
- Drive API: free today. Google has announced an **opt-in** paid tier from 01/04/2027. Without enrolling, a project keeps the standard limits, and requests above them are slowed down, not billed.
  So: never enrol, never attach a billing account. BuildLedger already waits and tries again when Google asks it to slow down.
- The storage used counts against the owner's own Google storage.

## What is proven
Everything behind the sign-in was tested against a stand-in for Drive. **Sign-in, Drive, backup, restore and sync have never run against Google itself.** Until they have, with a test account,
the Google edition must not be called ready for use. What the owner has to set up: `GOOGLE_SETUP.md`.

## Sources
- https://firebase.google.com/pricing, https://firebase.google.com/docs/auth/limits, https://firebase.google.com/support/privacy
- https://developer.android.com/identity/authorization (sign-in and permission are to be two separate steps)
- https://developers.google.com/workspace/drive/api/guides/api-specific-auth (scope `drive.appdata`), https://developers.google.com/workspace/drive/api/guides/limits
