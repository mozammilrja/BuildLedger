# Privacy

There is no advertising, no analytics and no developer server, in either version of the app.

- **Offline version:** has no internet permission. It can't send anything anywhere.
- **Google version:** has the internet permission for one purpose: your own encrypted backups and sync, if you connect an account. Until you do, it sends nothing either.

- Records, photos and documents are stored encrypted on your phone (`SECURITY.md`).
- Files leave the app only when you export, download, share or back them up. Exported reports and payment PDFs are plain files with names, dates and amounts: "Download" puts them into the phone's Downloads folder, where you and apps that may read your files find them. BuildLedger doesn't delete them there.
- Bill scanning runs on the phone. The Google library it uses contains a usage logger; its sender is removed from the app.
- Camera and notification permissions are asked for when needed and can be refused.
- **Microphone:** used only if you switch on voice entry and tap a microphone in a text field. BuildLedger asks Android for the recognition that runs on the phone itself; if there is none, voice entry isn't
  offered. It never uses the online one. The sound is not stored; you see the text before it is saved. The recognition itself is part of the phone (usually made by Google), not of BuildLedger.

## If you connect a Google account
- Google tells the app your e-mail address. It is shown to you and stays on the phone. It is in no backup, and nobody else receives it.
- The app may use only a hidden folder that Google Drive keeps for it. It can't see your other files.
- Everything in that folder is encrypted on your phone first, with your recovery password and key. Google can see how many files there are, their size and time, a random number for each
  phone, and that they come from BuildLedger. It can't read records, photos or file names.
- The developer receives nothing.
- Disconnecting stops backups and sync. Your records stay on the phone and the encrypted files stay in your account; you can delete them in Google Drive under Settings, Manage apps.
