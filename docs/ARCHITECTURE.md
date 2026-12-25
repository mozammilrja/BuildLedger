# Architecture

BuildLedger is a single-activity, offline-only Android app in Kotlin and Jetpack Compose. It is built as a multi-module
Gradle project with unidirectional data flow: Room → repositories → ViewModels (`StateFlow`) → composables → user events → repositories.

## Modules

```
app                    Application (Hilt), MainActivity, NavHost, app lock, manifest, icons
core/common            Dispatchers, TimeSource, Outcome (pure Kotlin)
core/model             Money (paise), IndianFormat, Qty, domain enums (pure Kotlin)
core/finance           Financial engine, reconciliation, allocation, inventory and measurement maths (pure Kotlin)
core/calculations      50 construction calculators behind one Calculator contract (pure Kotlin)
core/parsing           Text / CSV / OCR-text parsing for Smart Import (pure Kotlin)
core/testing           Shared test helpers (pure Kotlin)
core/database          Room entities, DAOs, views, FTS, migrations, exported schemas
core/security          Keystore wrapper, DB key, backup crypto, PIN hashing, lockout policy
core/data              Hilt data module, SQLCipher factory, repositories, DataStore, FileStore, reminders, OCR
core/backup            Encrypted .blbak export / verified transactional restore
core/reporting         Report model, report builders, PDF/CSV/XLSX/JSON/text/image exporters
core/designsystem      Tokens, fonts, Material Symbols, components (no data dependencies)
core/ui                Finance-aware UI pieces, image loading, camera, sharing
core/navigation        261 @Serializable routes, top-level tabs, bottom-nav screen map
feature/*              15 feature modules grouped by design module (see below)
```

Feature modules, by design screen range: `onboarding` (001–005), `dashboard` (006–010), `projects` (008, 011–025),
`work` (026–040), `workforce` (041–070), `ledger` (071–090), `expenses` (091–105), `calculators` (106–155),
`tiles` (156–175), `materials` (176–195), `site` (196–205), `vault` (206–220), `importer` (221–230),
`reports` (231–245), `settings` (246–260, including search and reminders).

The handover proposed one module per concern (24 feature modules). Related screen ranges were grouped (e.g. workers + attendance,
materials + inventory + suppliers) to keep Gradle configuration and build memory reasonable; package boundaries stay separate.

## Dependency rules
- `feature:*` → `core:data`, `core:ui`, `core:designsystem`, `core:navigation`, `core:model`, `core:finance`. Features never depend on each other;
  they communicate only through typed routes.
- Pure Kotlin modules (`model`, `finance`, `calculations`, `parsing`) have no Android dependency and are unit-tested on the JVM.
- Composables never touch DAOs or do arithmetic on money. Balances always come from `FinanceRepository` → `FinancialEngine`.

## Data flow
- DAOs expose `Flow`s; repositories combine them. `FinanceRepository.observeFinance(projectId)` merges 16 table flows into a
  `ProjectLedger` and runs the engine on `Dispatchers.Default`, emitting `ProjectFinance` (per-account summaries + project totals).
- Writes go through repositories, which validate (`Outcome.Invalid` with field → message), run in a Room transaction,
  append to `audit_log`, update the FTS `search_index`, and re-run discrepancy detection where money is involved.
- ViewModels expose immutable state via `stateIn(WhileSubscribed(5 s))`; one-off messages via `SharedFlow`.

## Navigation
Type-safe Navigation Compose. Every design screen has a route class `SNNNName` generated from `design/screen_index.csv`
(`scripts/generate_routes.py`). Sheets and dialogs from the design (quick add, project switcher...) are `dialog<>` destinations.
See `docs/NAVIGATION.md`.

## Dependency injection
Hilt. `DataModule` provides the encrypted database, DAOs, dispatchers, `TimeSource` and the application scope.
Repositories are `@Singleton` with constructor injection; ViewModels are `@HiltViewModel`.

## Threading and performance
- Room queries are suspend/Flow (never main thread); file and report work run on `IoDispatcher`; finance computation on `Default`.
- Lists use `LazyColumn`/`LazyVerticalGrid` with stable keys; images load thumbnails through Coil (local files only).
- Startup does no work beyond opening the database and reading preferences; WorkManager initialises on demand.

## Additions in the stabilisation phase (schema v5–v7)
- **Payment allocations (v5):** `core/finance/PaymentAllocations.kt` holds the pure rules (`AllocationMath`).
  `AllocationRepository` validates and appends in one transaction. Worker and contractor "paid" figures come only from
  allocations, via `FinanceRepository.workerPayments` / `recipientLines`. UI: 075 "Received by" and the 082 unallocated
  line.
- **Hand-over between screens:** values passed between screens always go through the receiving screen's
  `NavBackStackEntry.savedStateHandle`. A ViewModel's injected SavedStateHandle is a different store, so calculator
  screens forward entry values with `BridgeEntryValues` → `CalculatorViewModel.deliver`.
- **Reporting:** `ReportRepository` builds format-neutral `Report` sections from the engine (statements reconcile with
  engine totals). `ReportExporter` renders them to PDF, XLSX, CSV, JSON, TXT, PNG and JPEG with platform APIs only.
  Photos are downscaled to 150 dpi with EXIF orientation applied.
- **Background work:**
  - AlarmManager reminders with 10-minute windows, rescheduled at boot, at app start and after restore.
  - A WorkManager `DailyAlertWorker` for the attendance and site-check notifications.
- **Security shell:** the lock is an overlay above a single NavController (navigation state survives locking). It uses
  FLAG_SECURE while locked and a monotonic-clock lockout.
- **Release build:** ARM ABIs only, R8, and ML Kit's telemetry backend registry removed. Signing credentials come from
  the environment or an untracked file (`RELEASE_SIGNING.md`).
- **Device verification tooling:** `scripts/adb_safe` plus `device_gate.sh` (expiring authorisation, halt on refusal,
  exact Verify package), with a Claude Code hook blocking raw adb. See `DEVICE_TEST_LOG.md`.
