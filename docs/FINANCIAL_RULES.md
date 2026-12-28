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
   (`unverifiedOverpayment` until the owner decides about it, then `verifiedCredit`). `netDifference = total cost − total paid` is
   shown for information only and never used to settle an account.
4. **No double counting.** Attendance on fixed/area/milestone accounts is informational; material consumption creates no
   cost; an expense linked to a purchase is informational.
5. **History is preserved.** Wage rates are snapshotted onto each attendance row; rate changes add rows to `rate_history`.
   Deleting a payment is a soft delete; reversals are new rows referencing the original. All changes go to `audit_log`.
6. **Nothing is corrected silently.** `ReconciliationDetector` raises findings (overpayment, possible duplicate = same amount on
   the same account within 7 days, unless the payments name different people); they stay "Pending verification" until the owner verifies, resolves or dismisses them with a note.
   Each of the three ends the warning about an overpayment, for the amount it was about: if more is overpaid later, it is asked again. No decision changes an amount; what is overpaid stays on its
   account as `verifiedCredit`. (Until 2.1.4 only "Verify" ended it, and it covered any amount from then on.) With two phones, a decision holds for the amount its owner saw.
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

## Wages by person (2.1, screens 293 to 296; no change to the database)
- **Remaining = wages earned − payments naming this person, for each work account on its own**, and only on accounts that pay by the day or hour. On work with an agreed price attendance is for reference; nothing is owed for it.
- What one person was paid ahead on one work lowers neither what is owed to them for other work nor what others get. The total to pay is the sum of the remaining amounts only.
- The statement (`WorkforceMath.statement`) lists days and payments by date, on one day the work before the money. Its last line always equals the balance (`position`), tested with random ledgers.
- Paying a person (294) makes an ordinary payment of the work account that names the worker. What is more than the remaining amount becomes a separate advance, stored together with it or not at all. It asks first when the same amount
  was just recorded for the same person, when something is paid ahead, and when the account as a whole is overpaid by it, for example because earlier payments name nobody.
- **A payment for wages that doesn't say who got it is taken off nobody's wages.** The versions before 2.0.0 recorded all of them like that, at best with a typed name. Every place that shows what remains says how much isn't counted yet,
  and paying somebody asks first when the same amount is among it.
- **Screen 296 puts it right:** one person gets what is still open of a payment. That appends to the payment's allocations; it creates no payment and no cost, and no total changes. It can be taken back, and the history keeps both.
- **Who it was is only a suggestion** (`PayeeNames`): somebody with exactly the typed name, or the only one who can be meant by it or by the note; without any word about a person, the only one who worked there. In doubt nobody. A person confirms it, one by one or all together. In the payment form (073) it is the same: the
  line "Count it for …" is there before saving and can be switched off.
- A payment that two phones gave to different people counts for more than was paid. It is listed with the others, to be put right on its own page.
- Two equal payments within a week are a possible duplicate unless it is known that different people got them, whether that was said when paying or later.
- **Kinds of worker** (`WorkerKind`): whatever a kind is called, it changes no amount (tested with random ledgers). A name the user typed also says whether the wages stand with labour or with mistris and other trades; that only decides the line they are shown on.
- **Payment PDF (300, `WageReport`):** the figures of 293 and 295 on paper, for all dates or a period. For one kind of work it holds only what belongs to it, says so, and leaves out payments that name no work. A period begins with what remained before it, and two periods that follow each other fit together (`WorkforceMath.period`). Remaining and paid ahead stand in two columns; for somebody
  with several works they are added up separately, and in a period every work has a line of its own. Payments that name nobody are listed apart and in nobody's sum. The signature line only confirms the payments listed; it changes nothing.

## Work by category (2.1.1, screens 297 and 298; no change to the database)
Everything is worked out from the ledger; nothing is stored for it, and nothing here is part of a total.
- **Labour and mistri** are the wages of the work account, divided by what each person works as. Together with an agreed price, extra work, bonuses and deductions they are exactly the cost of the account (`CategoryMath.work`, tested with random ledgers).
  On work with an agreed price the days are shown for reference and cost nothing extra.
- **Material counts here when it is used for the work.** What was bought for the work costs what its bill says, with the transport on it and with what arrived broken, whatever the same material costs elsewhere or later. What came out of the
  store costs the average of the other bills. In the totals of the project it counts once, when it is bought. So the categories together are not the cost of the house: what is still in the store is missing.
- **Bought for a work (179):** one step records the bill on the supplier's account, the delivery, and its use for the work. The bill counts once. A bill with several materials names the work for each; the transport on it is divided by their cost.
- **Paid already (179):** the bill and an ordinary payment to the supplier for the same amount and day are recorded together or not at all, and once. If the purchase is taken back later, the payment stays and shows as paid ahead.
- **Correcting a purchase (299)** changes its lines, their stock entries and their use for the work, all in one step or not at all; nothing counts twice, also when two phones correct the same bill. **Taking it back** makes it no cost, no debt and no stock; it stays in the list as
  cancelled. Both write what it was before into the history. They are refused if more would then be used than was bought, or if an expense belongs to the purchase, which would drop out of every total.
- **Left over:** material goes back into the store (298, 182), never more than was used. It no longer counts for the work; the total of the project stays, because it was paid for.
- **Other costs** are expenses recorded for the work. An expense that belongs to a purchase is left out, because the material is counted already.
- **Paid, still to pay, paid ahead** come from the ledger. What was paid ahead on one work is never taken off what is owed for another.
- **How far** is what was entered for the work; a completed work is 100 %. For several works it is their average, and 100 % only when all are finished.
- **Still to come is an estimate,** from 10 % on: labour and mistri as before for the rest of the work, what was planned and isn't measured yet at its rate, and tiles for rooms that are still planned. Other material is not estimated, because most of it is bought at the
  beginning. The page says so.
- **Price per sq ft:** everything divided by the measured size, for tiles by the list of all floors and walls. Until the work is finished it is worked out from the estimated final cost and says "Probably".

## Sharma Residence reference (unit-tested)
| Account | Cost | Paid | Result |
|---|---|---|---|
| A — Labour 4.5 × ₹500 + Mistri 12.5 × ₹800 | ₹12,250 | ₹19,300 (incl. two ₹8,650) | Possible overpayment ₹7,050 — Pending verification |
| B — 10 × ₹700 | ₹7,000 | ₹4,500 | Due ₹2,500 |
| C — Fixed contract | ₹50,000 | ₹40,000 | Due ₹10,000 |
| D — 26.5 × 53 × 2 = 2,809 sq ft × ₹65 + ₹30,000 extras | ₹2,12,585 | ₹2,00,000 | Due ₹12,585 |
| **Project** | **₹2,81,835** | **₹2,63,800** | Gross dues ₹25,085 · Unverified overpayment ₹7,050 · Net difference ₹18,035 |

The same figures are produced end-to-end through the database by `DemoDataSeeder` (instrumented test).
