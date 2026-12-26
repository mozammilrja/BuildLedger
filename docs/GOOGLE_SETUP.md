# Google set-up (for the owner; needed only for sign-in and Drive)

Only you can do this: it needs your Google account. It costs nothing. No secret is created, and nothing from here goes into Git except the client id, which is public.

1. https://console.cloud.google.com → create the project **BuildLedger**.
2. **APIs & Services → Library** → enable **Google Drive API**.
3. **Google Auth Platform** (consent screen) → External; app name BuildLedger; your e-mail. Scopes: `openid`, `.../auth/userinfo.email`, `.../auth/userinfo.profile` and
   **`.../auth/drive.appdata`** only. That last one covers a hidden folder for this app; it can't see your other files. Add your account as a test user.
4. **Clients → Create client → Android**, twice:

   | For | Package name | SHA-1 |
   |---|---|---|
   | Production | `com.buildledger.home` | `7D:52:D6:1F:9F:C5:98:5D:DF:B2:17:1B:A1:45:F9:CA:79:5D:8C:0C` |
   | Testing (BuildLedger Verify) | `com.buildledger.app.verify` | `F6:70:56:69:92:9A:A2:1B:5E:1E:FD:29:5D:C9:A4:91:DC:A5:0A:60` |
5. **Create client → Web application**, name "BuildLedger sign-in", no addresses. Copy its **client id** (ends in `.apps.googleusercontent.com`). Ignore the client secret:
   the app doesn't use it. Don't send it to anyone.
6. Send me that client id. It goes into the build with `scripts/gw :app:assembleGoogleRelease -PBL_GOOGLE_CLIENT_ID=<id>`. For real tests, use a separate Google account made for testing, not your own.

While the project is in "Testing", Google allows only the listed test users and ends their Drive access after 7 days. Before a public release it has to be set to
"In production"; check then which verification Google asks for.

## Before the Google edition is given to anyone
The edition is on hold (owner, 26/12/2026); the Offline edition doesn't wait for it. Still to do, besides testing sign-in, backup, restore, sync and conflicts with a real account:
- **Sentences that are only true offline.** With cloud backup switched on, encrypted copies do leave the phone, but these still say that nothing does: introduction ("never leave your phone"), photos and documents ("only on this phone"),
  import and attendance export ("Nothing leaves"), camera, lock screen. In the Offline edition they are true.
- **Privacy policy page** at a public address, which Google asks for before the project can be set to "In production".
