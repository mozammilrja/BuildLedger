# Database migrations

Room schema exports: `core/database/schemas/com.buildledger.core.database.BuildLedgerDatabase/{1..13}.json`.
`BuildLedgerDatabase.MIGRATIONS` lists every step. Destructive fallback is never enabled.

| Step | Change | Data handling | Test (`MigrationTest`) | On device |
|---|---|---|---|---|
| 1→2 | `buildings.widthFt/lengthFt`; `work_categories.groupName` | Built-in categories get their group; footprint columns start empty | `migrateAll_keepsData` | passed |
| 2→3 | `contractors.contactPerson`, `defaultPricing` | Contact person defaults to empty, pricing to null | `migrateAll_keepsData` | passed |
| 3→4 | `adjustments` rebuilt with contract / milestone foreign keys; `retention_releases` table (append-only, unique `operationId`) | Every row keeps its id; holdbacks already fully released become one `legacy-<id>` release each | `migrate3to4_convertsLegacyReleasesOnce` | passed |
| 4→5 | `payment_recipient_allocations` (append-only, unique `(operationId, recipientKey)`) | Each payment naming a worker (else a contractor) gets exactly one allocation, `migrated-<paymentId>`, via INSERT OR IGNORE (re-running changes nothing); reversals get none; payments are untouched | `migrate4to5_allocatesDirectPaymentsExactlyOnce` | passed |
| 5→6 | `materials.archivedAt` (nullable) | All materials stay active | `migrate5to6_materialsStayActive` | passed |
| 6→7 | `site_logs.stage` (TEXT, default `''`) | Existing diary text and headcount unchanged | `migrate6to7_diaryEntriesKeepTheirText` | pending (next authorised session) |

## Real data
- **v3→v4:** applied on the phone to your own install on 24/12/2026 (by opening the updated debug app). Totals were
  unchanged, and the cold start took 1.08 s.
- **v5–v7:** your own install has not been updated since. When it is updated, Room applies v4→v7 in order on first launch.
  Make an encrypted backup (254) first, as with any update.

## Backups
A `.blbak` records its schema version. Restore refuses a backup from a newer schema. An older backup is migrated by the
same migrations after it is restored.

## v9 to v11 (2.0)
- **v9:** sync versions, peers, outbox and aliases; four columns on `sync_conflicts`.
- **v10:** stages get `skipped`, `startedEpochDay`, `budgetPaise`, `days`; projects get `contingencyBp`; tables for stage links, order, milestones, material needs, funding, receipts, loans, loan payments.
- **v11:** snags get `correctiveAction` and `checkedBy`; tables for quotations, estimate, room openings and items, inspections, incidents, warranties, maintenance, handover, formulas.

- **v13 (2.1.1):** `workers.trade`, what the user calls a kind of worker that is none of the known ones; empty for everybody at first (`migrate12to13_keepsWorkers`).
- **v12:** `sync_aliases.told` and the table `sync_loose`: merged records are told to all phones, references wait for a record that hasn't arrived yet.

Only new tables and columns with defaults; no existing row changes. Tested step by step and from version 1 to 13. Backups written by the real 1.0.0, 1.1.0 and 1.2.0 were restored and compared cell by cell (`OldBackupsTest`).
