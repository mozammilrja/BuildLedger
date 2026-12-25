# Contributing

Thank you for helping people keep track of their house.

- Open an issue before larger changes.
- **Never attach real records, bills, photos, backups or names.** Use the sample project.
- Money is `Long` paise or `BigDecimal`, never `Float` or `Double`. Never set one account's overpayment against another's dues. Totals come from the finance engine, nowhere else.
- No network access in the offline app, no analytics, no required account.
- A change needs a test that fails without it. Don't loosen existing tests. Database changes need a migration and a migration test.
- The app's texts are in English only.

By contributing you license your work under GPL-3.0-or-later with the permission in `COPYING-EXCEPTION.md`.
