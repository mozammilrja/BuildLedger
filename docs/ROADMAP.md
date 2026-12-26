# Roadmap

> **State on 26/12/2026:** everything up to 2.0.0 is built and signed; 2.0.1 corrects what the first session on a phone found; 2.1.0 adds wages by person. Left: the hand checks on the phone, and the real Google account (`FEATURE_MATRIX.md`).

> **Order set by the owner on 25/12/2026:** 1.2.0 identities, recovery key, automatic backups (built) → 1.3.0 Google sign-in and cloud recovery → 1.4.0 sync → 1.5.0 Simple Mode and accessibility →
> 1.6.0 construction journey and budget → 1.7.0 quotations, BOQ, rooms → 1.8.0 quality, tools, reports → 1.9.0 warranty, maintenance, publication → 2.0.0 everything verified.
> It replaces the order in the table below, which stays for its contents.

Released in small, finished steps. A version is only called ready when its tests pass and its limits are written down.

| Version | Content | Needs from the owner |
|---|---|---|
| **1.1.0** | Encrypted photos and documents; saved photos survive a power cut | Signing password |
| **1.2.0** | Stable record ids and change log (schema v8), recovery key, backup schedule and history, all on the phone | |
| **1.3.0** | Construction journey, stage, floor and room budgets, funding and EMI | |
| **1.4.0** | Quotations and BOQ, room specifications, checklists and inspections, warranty and maintenance, their reports | |
| **1.5.0** | Simple Mode, accessibility, tablet and landscape | |
| **2.0.0** | Google sign-in, encrypted Drive backup, sync between phones; build without Google libraries | Google Cloud project, licence decision |

Order: ids before sync, because every new table should be syncable from the start. Google comes last because it needs an outside account and everything
else doesn't.
