# Financial rules

Implemented in `core/finance` (`FinancialEngine`, `ReconciliationDetector`, `PaymentAllocator`, `InventoryMath`,
`MeasurementMath`) and fed by `FinanceRepository`. Tested in `core/finance/src/test` against the Sharma Residence fixture.

## Representation
- Money is `Money(paise: Long)`; overflow-checked arithmetic. Decimal quantities are `BigDecimal` stored as exact text.
  Multiplying money by a quantity rounds half-up to the nearest paisa. Float/Double are never used.
- Display uses the Indian numbering system (`₹2,81,835`) and DD/MM/YYYY.

## Authoritative sources (nothing is stored as an editable total)
| Cost source | Counts as cost when |
|---|---|
| Attendance (days × captured daily rate, hours × hourly rate, overtime hours × OT rate) | Account pricing is Daily wage or Hourly, and the day is not covered by a contract |
| Verified measurements × account unit rate | Pricing is Area, Volume or Quantity |
| Contract amount | Pricing is Fixed (linked contract, else the account's agreed amount) |
| Sum of milestones | Pricing is Milestone |
| Approved additional work / variation orders, charges | Always (on that account) |
| Discounts, deductions, penalties | Reduce cost; bonuses add |
| Retention | Doesn't change cost; reduces "payable now" |
| Supplier purchases (items × rate + transport) | Delivered bills; purchase orders and cancelled bills are excluded |
| Standalone expenses | Unless linked to a purchase (that purchase already counts) |

## Rules
1. **A payment never increases cost.** Payments, advances, refunds and reversals only change "paid".
2. **Each account balances on its own.** `balance = total cost − total paid`. Positive = outstanding, negative = overpayment.
3. **No cross-account offsetting.** Project gross dues = sum of positive balances only. Overpayments are summed separately
   (`unverifiedOverpayment` until the owner verifies, then `verifiedCredit`). `netDifference = total cost − total paid` is
   shown for information only and never used to settle an account.
4. **No double counting.** Attendance on fixed/area/milestone accounts is informational; material consumption creates no
   cost; an expense linked to a purchase is informational.
5. **History is preserved.** Wage rates are snapshotted onto each attendance row; rate changes add rows to `rate_history`.
   Deleting a payment is a soft delete; reversals are new rows referencing the original. All changes go to `audit_log`.
6. **Nothing is corrected silently.** `ReconciliationDetector` raises findings (overpayment, possible duplicate = same amount on
   the same account within 7 days); they stay "Pending verification" until the owner verifies, resolves or dismisses them with a note.
7. **Allocations stay inside one account.** `PaymentAllocator` fills open dues oldest-first and reports the unallocated rest.

## Payment allocations (schema v5)
- A payment is recorded once on its account. **Allocations** say which worker(s) or contractor received it (individual,
  contractor, group/split, partial). They never create a payment or a cost and never change an account balance.
- Worker and contractor "paid" figures use **only** allocations; an account-level payment is never spread across workers
  automatically. What isn't allocated is shown as *unallocated* (payment detail 075, account ledger 082).
- Rules (validated in one write transaction, `AllocationMath.validate` + `AllocationRepository.allocate`): the allocation
  references the original payment; recipients must be linked to the payment's account (attendance, assignment, the
  account's / a contract's contractor and their workers or groups, or named on the payment); total allocated ≤ payment;
  reversal entries can't be allocated; deleted or reversed payments can't receive new allocations, and their existing
  allocations stop counting together with the payment (kept on record).
- Append-only: each operation appends signed delta rows with the resulting target; corrections need a reason and keep the
  history. Each operation has a unique `operationId` — a retry with the same details returns the existing rows, a different
  request with the same id is rejected.
- The worker / contractor chosen on the payment form is an explicit allocation of the full amount. Editing the payment moves
  that direct allocation with it (as a correction) only while it is the sole allocation; otherwise reducing the amount below
  the allocations or moving the payment to another account is refused.
- Invariant (tested on JVM and device): for every account, allocated + unallocated = the engine's net paid
  (payments + advances − refunds, excluding deleted and reversed).
- Migration v4 → v5: each pre-v5 payment naming a worker (else a contractor) becomes exactly one allocation of its full
  amount (`migrated-<paymentId>`, idempotent); reversal entries get none.

## Sharma Residence reference (unit-tested)
| Account | Cost | Paid | Result |
|---|---|---|---|
| A — Labour 4.5 × ₹500 + Mistri 12.5 × ₹800 | ₹12,250 | ₹19,300 (incl. two ₹8,650) | Possible overpayment ₹7,050 — Pending verification |
| B — 10 × ₹700 | ₹7,000 | ₹4,500 | Due ₹2,500 |
| C — Fixed contract | ₹50,000 | ₹40,000 | Due ₹10,000 |
| D — 26.5 × 53 × 2 = 2,809 sq ft × ₹65 + ₹30,000 extras | ₹2,12,585 | ₹2,00,000 | Due ₹12,585 |
| **Project** | **₹2,81,835** | **₹2,63,800** | Gross dues ₹25,085 · Unverified overpayment ₹7,050 · Net difference ₹18,035 |

The same figures are produced end-to-end through the database by `DemoDataSeeder` (instrumented test).
