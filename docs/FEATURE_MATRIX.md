# Feature matrix (27/12/2026, 2.1.4, branch `develop/2.0`)

"Done" means implemented and tested in this repository. Nothing here is a promise about a date.

| Phase | Area | Already there | Missing |
|---|---|---|---|
| 0 | Audit | Done: this file, `ROADMAP.md`, `SYNC_ARCHITECTURE.md`, licences | |
| 1 | Google account | Written, in a build of its own: sign-in, separate permission for the hidden Drive folder, sign-out, change of account. Without an account everything works. Firebase reviewed and not used (`AUTHENTICATION.md`) | Test with a real account (needs `GOOGLE_SETUP.md`) |
| 2 | Backup | Manual, automatic and cloud backups, all encrypted; recovery password and key that can be changed with a new encryption key; retention, history, checks, failure notice, Wi-Fi rule, cleanup of unused cloud files, crash-safe restore, comparison after a restore, backups of all earlier versions | Real Drive test |
| 3 | Sync | Works offline, encrypted, several phones, conflicts decided by the owner, an offer accepted on two phones is one account, joining with own records, interruptions, retries | Real Drive test |
| 4 | Security | Encrypted database, files and backups, app lock, PIN, fingerprint, private Recents, notices with or without details, recovery key, key change | |
| 5 | Construction journey | 25 stages and own ones, rename, reorder, skip, dependencies, planned and real dates, milestones, material needs, costs, diary | Photos and workers directly on a stage (they are reached through its work accounts) |
| 6 | Budget | Overall, category, stage and room budgets, floor totals, reserve, forecast, alerts, funding, loans with EMI, interest and principal, cash flow | |
| 7 | Quotations, BOQ | Offers, comparison, estimate, planned against real quantities, conversion into an account or order once | |
| 8 | Rooms | Sizes, openings, areas, finishes, points, fittings, furniture, estimate and budget per room | Photos tied to a room on the plan screen |
| 9 | Quality | 11 checklists, own points, inspections, approvals, snags with corrective action, incidents, curing | Own checklist templates |
| 10 | Tools | 50 calculators, EMI, rough house cost, own formulas, offline bill scan with tax and lines (needs no Google services), CSV and text import, voice entry on the phone | Voice entry with real speech |
| 11 | Maintenance, warranty | Warranties, recurring maintenance with history, daily notice, handover per work | |
| 12 | Interface | Light, dark, system, high contrast; Simple and Advanced Mode; text to 150 % on top of Android's own size; every page checked on 17 kinds of displays; less movement; screen reader names; side menu, two columns and card rows for tablets and landscape | About 900 older texts are in code; most older screens use one centred column on tablets |
| 13 | Screens | 301 routes: 261 of the design and 40 added, all registered and opened in tests | |
| 14 | Reports | 21 reports, among them wages and payments for one worker or for all; PDF, Excel, CSV, JSON, text, PNG, JPEG | |
| 15 | Open source | GPL-3.0-or-later with a permission for the Google libraries, contributor files, CI, clean export, original icon | Build without ML Kit (F-Droid) |
| 16 | Database | 79 tables, foreign keys, migrations 1 to 13 tested, audit log, permanent ids | |
| 17 | Tests | 445 computer and 188 device tests, among them accessibility of every screen, every button, every form after Android closed the app, and random sync histories | Real account, the full suite on a phone, screenshot comparison |
| 18a | Wages by person (2.1) | Every labourer and mistri: days, payments with dates, what remains; pay one person or see everybody; advances; the same wage for two people is no duplicate; payments recorded without the worker are given to somebody in one tap. Since 2.1.1 a payment PDF for each by name, for one type of worker, one kind of work or all, with wage rate, dates and what remained, to download or share; more than 40 kinds of worker and any name the user types | |
| 18b | Work by category (2.1.1) | A page for every kind of work, the user's own ones too (painting, putty): each kind of worker with days, rate and cost, who works there, material, other costs, how far, still to pay, estimate, final cost, price per sq ft; buying for a work; correcting and taking back a purchase; material back into the store; all tiles in the house, floor and walls | An estimate for material other than tiles |
| 18 | Performance | The database key is worked out once, so the figures are there sooner; large-data measurements on the emulator; starts, scrolling, memory and battery on a Nothing Phone (2a) | Bill scan, export and backup times on the phone, baseline profile |
| 19 | Release | 1.0.0, 1.1.0, 1.2.0 signed and unchanged; 2.0.0, 2.0.1, 2.1.0, 2.1.1 and 2.1.2 signed with a new key, not published; 2.1.3 signed and published on GitHub 27/12/2026; 2.1.4 signed 27/12/2026 | Hand checks on the phone, the real Google account |

**Languages:** English only, settled by the owner on 25/12/2026. No translations are built; new texts go into string resources so languages can be added later.
