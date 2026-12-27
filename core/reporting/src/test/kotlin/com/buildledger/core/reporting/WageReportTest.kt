package com.buildledger.core.reporting

import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.AttendanceLine
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.random.Random

/** The payment PDF says what the app says: for one worker and for everybody, in any period, to the paisa. */
class WageReportTest {
    private val start = LocalDate.of(2026, 12, 1).toEpochDay()
    private fun work(id: Long, code: String, name: String, p: PricingMethod = PricingMethod.DAILY_WAGE) = WorkAccountEntity(id = id, projectId = 1, categoryId = 1, code = code, name = name, pricing = p, createdAt = 0, updatedAt = 0)
    private fun worker(id: Long, name: String, role: WorkerRole = WorkerRole.MISTRI, trade: String = "") = WorkerEntity(id = id, name = name, role = role, trade = trade, createdAt = 0, updatedAt = 0)
    private fun day(id: Long, w: Long, a: Long, day: Int, rate: Long = 700, fraction: String = "1", note: String = "") = AttendanceEntity(id = id, projectId = 1, workerId = w, workAccountId = a, epochDay = start + day, status = if (fraction == "0") AttendanceStatus.ABSENT else if (fraction == "0.5") AttendanceStatus.HALF_DAY else AttendanceStatus.PRESENT, fraction = BigDecimal(fraction), dailyRatePaise = rate * 100, note = note, createdAt = 0, updatedAt = 0)
    private fun pay(id: Long, w: Long?, a: Long?, day: Int, amount: Long, type: PaymentType = PaymentType.PAYMENT, mode: PaymentMode = PaymentMode.CASH, note: String = "", deleted: Boolean = false, name: String = "") =
        PaymentEntity(id = id, projectId = 1, workAccountId = a, workerId = w, type = type, amountPaise = amount * 100, epochDay = start + day, mode = mode, payeeName = name, notes = note, verification = VerificationStatus.VERIFIED, deletedAt = if (deleted) 1 else null, createdAt = 0, updatedAt = 0)
    private val works = listOf(work(1, "A", "Painting"), work(2, "B", "Putty"), work(3, "C", "Electrical", PricingMethod.FIXED))
    private val people = listOf(worker(1, "Ganesh"), worker(2, "Raju", WorkerRole.OTHER, "Putty mistri"), worker(3, "Suresh", WorkerRole.LABOUR), worker(4, "Nobody yet"))

    private fun house(days: List<AttendanceEntity>, pays: List<PaymentEntity>): Pair<ProjectFinance, List<AttendanceFact>> {
        val named = pays.filter { it.workerId != null }.map { AllocationRepository.row(it, Recipient.worker(it.workerId!!), Money(it.amountPaise), Money(it.amountPaise), "p${it.id}", "", 0) }
        val pf = FinanceRepository.empty().let { e -> e.copy(ledger = e.ledger.copy(accounts = works, attendance = days, payments = pays, allocations = named)) }
        return pf to days.map { d -> val w = people.first { it.id == d.workerId }; AttendanceFact(d.id, d.workAccountId, d.epochDay, AttendanceLine(d.workerId, w.role, d.fraction, dailyRate = Money(d.dailyRatePaise), trade = w.trade)) }
    }
    private fun report(h: Pair<ProjectFinance, List<AttendanceFact>>, from: Int? = null, to: Int? = null) = WageReport(h.first, h.second, people, DateRange(from?.let { LocalDate.ofEpochDay(start + it) }, to?.let { LocalDate.ofEpochDay(start + it) }))
    private fun List<ReportSection>.table(heading: String) = filterIsInstance<ReportSection.Table>().first { it.heading.startsWith(heading) }
    private fun List<ReportSection>.summary() = filterIsInstance<ReportSection.KeyValues>().first().rows
    private fun List<ReportSection>.value(label: String) = summary().let { l -> l.firstOrNull { it.first == label } ?: l.first { it.first.startsWith(label) } }.second
    private fun money(s: String) = if (s.isEmpty()) Money.ZERO else Money(ReportExporter.numericValue(s)!!.movePointRight(2).longValueExact())

    private val sample = house(
        listOf(day(1, 1, 1, 0), day(2, 1, 1, 1), day(3, 1, 1, 2, fraction = "0.5", note = "left early"), day(4, 1, 2, 3, 800), day(5, 2, 2, 1), day(6, 3, 1, 1, 500)),
        listOf(pay(1, 1, 1, 1, 1_000, mode = PaymentMode.UPI, note = "to Ganesh"), pay(2, 1, 2, 4, 1_000, PaymentType.ADVANCE), pay(3, 3, 1, 5, 500), pay(4, null, 1, 5, 250, name = "ganesh?"), pay(5, 1, 1, 6, 999, deleted = true)))

    @Test fun oneWorker_everyPaymentWithDate_andWhatRemainedAfterIt() {
        val s = report(sample).ofOne(people[0])
        assertEquals("the rate was different on two works", "₹700 to ₹800 per day", s.value("Wage rate")); assertEquals("3.5 days", s.value("Days worked")); assertEquals("₹2,550", s.value("Wages earned")); assertEquals("₹2,000", s.value("Paid")); assertEquals("₹750", s.value("Remaining to pay")); assertEquals("money paid ahead for B doesn't lower what is owed for A", "₹200", s.value("Paid ahead, kept apart"))
        assertEquals(listOf(listOf("02/12/2026", "UPI", "Account A — Painting", "to Ganesh", "₹1,000", "₹400"), listOf("05/12/2026", "Advance, Cash", "Account B — Putty", "", "₹1,000", "−₹200")), s.table("Payments").rows); assertEquals("₹2,000", s.table("Payments").totals!![4])
        assertEquals(listOf(listOf("01/12/2026", "Full day", "₹700", "₹700", "", "₹700"), listOf("02/12/2026", "Full day", "₹700", "₹700", "", "₹1,400"), listOf("02/12/2026", "Paid, UPI, to Ganesh", "", "", "₹1,000", "₹400"), listOf("03/12/2026", "Half day, left early", "₹700", "₹350", "", "₹750")), s.table("Account A — Painting").rows)
        assertEquals(listOf(listOf("Account A — Painting", "2.5", "₹1,750", "₹1,000", "₹0", "₹750"), listOf("Account B — Putty", "1", "₹800", "₹1,000", "₹200", "₹0")), s.table("By work").rows); assertTrue(s.filterIsInstance<ReportSection.Paragraph>().any { "Signature or thumb print of Ganesh" in it.text })
    }

    @Test fun everybody_byName_andNobodysMoneyIsSetAgainstAnothers() {
        val s = report(sample).ofAll(false); assertEquals("3", s.value("Workers")); assertEquals("₹1,450", s.value("Remaining to pay")); assertEquals("₹200", s.value("Paid ahead")); assertEquals("₹250", s.value("Paid for wages without saying to whom"))
        assertEquals(listOf(listOf("Ganesh", "Mistri", "₹700–800", "3.5", "₹2,550", "₹2,000", "₹200", "₹750"), listOf("Raju", "Putty mistri", "₹700", "1", "₹700", "₹0", "₹0", "₹700"), listOf("Suresh", "Labour", "₹500", "1", "₹500", "₹500", "₹0", "₹0")), s.table("What remains").rows)
        assertEquals(listOf("02/12/2026 Ganesh ₹1,000 ₹400", "05/12/2026 Ganesh ₹1,000 −₹200", "06/12/2026 Suresh ₹500 ₹0"), s.table("Payments").rows.map { "${it[0]} ${it[1]} ${it[4]} ${it[5]}" }); assertEquals("ganesh?", s.table("Paid without saying").rows.single()[1])
        assertEquals("with every day of each of them", listOf("Ganesh, Account A — Painting: day by day", "Ganesh, Account B — Putty: day by day", "Raju, Account B — Putty: day by day", "Suresh, Account A — Painting: day by day"), report(sample).ofAll(true).map { it.heading }.filter { "day by day" in it })
    }

    @Test fun aPeriod_beginsWithWhatRemainedBefore() {
        val s = report(sample, 2, 4).ofOne(people[0]); assertEquals("₹400", s.value("Remaining before 03/12/2026")); assertEquals("₹1,150", s.value("Wages earned")); assertEquals("₹750", s.value("Remaining to pay on 05/12/2026")); assertEquals(listOf("03/12/2026", "Carried over from before", "", "", "", "₹400"), s.table("Account A").rows.first())
        val all = report(sample, 2, 4).ofAll(false); assertEquals("nobody disappears who still gets something", listOf("Ganesh, Account A" to "₹750", "Ganesh, Account B" to "₹0", "Raju" to "₹700", "Suresh" to "₹500"), all.table("What remains").rows.map { it.first() to it.last() }); assertEquals("Before", all.table("What remains").columns[4])
        val none = report(sample).ofOne(people[3]); assertEquals("₹0", none.value("Remaining to pay")); assertTrue(none.table("Payments").rows.isEmpty()); assertNull(none.filterIsInstance<ReportSection.Paragraph>().firstOrNull())
    }

    /** Only the tiles, only the painting: nothing of other works is in it, not even in the sums. */
    @Test fun oneKindOfWork_isOnItsOwn() {
        val (pf, facts) = sample; val painting = WageReport(pf, facts, people, DateRange.ALL, only = setOf(1L)); val all = painting.ofAll(true)
        assertEquals(listOf("Ganesh" to "₹750", "Suresh" to "₹0"), all.table("What remains").rows.map { it.first() to it.last() }); assertEquals("₹750", all.value("Remaining to pay")); assertEquals(null, all.summary().firstOrNull { it.first.startsWith("Paid ahead") }); assertEquals("₹250", all.value("Paid for wages without saying to whom")); assertEquals(2, all.table("Payments").rows.size)
        val ganesh = painting.ofOne(people[0]); assertEquals("₹1,000", ganesh.value("Paid")); assertEquals("₹700 per day", ganesh.value("Wage rate")); assertEquals(1, ganesh.table("Payments").rows.size); assertTrue(ganesh.none { it.heading.startsWith("Account B") || it.heading == "By work" })
        val putty = WageReport(pf, facts, people, DateRange.ALL, only = setOf(2L)).ofAll(false); assertEquals(listOf("Ganesh" to "₹0", "Raju" to "₹700"), putty.table("What remains").rows.map { it.first() to it.last() }); assertEquals("₹200", putty.value("Paid ahead")); assertEquals("nothing there", listOf("0", "0 days", "₹0", "₹0", "₹0"), WageReport(pf, facts, people, DateRange.ALL, only = emptySet()).ofAll(false).summary().map { it.second })
        // Both together are the whole.
        val whole = report(sample).ofAll(false); assertEquals(money(whole.value("Remaining to pay")), money(all.value("Remaining to pay")) + money(putty.value("Remaining to pay"))); assertEquals(money(whole.value("Paid")), money(all.value("Paid")) + money(putty.value("Paid")))
    }

    /** By the hour, with overtime, and somebody who has no day yet: the rate that applies now. */
    @Test fun theRate_isThatOfTheDays_elseTheOneThatAppliesNow() {
        val hour = AttendanceFact(1, 1, start, AttendanceLine(2, WorkerRole.OTHER, BigDecimal.ZERO, WageBasis.HOURLY, BigDecimal(6), dailyRate = Money.rupees(700), hourlyRate = Money.rupees(90), trade = "Putty mistri")); val more = AttendanceFact(2, 1, start + 1, AttendanceLine(2, WorkerRole.OTHER, BigDecimal.ONE, overtimeHours = BigDecimal(2), dailyRate = Money.rupees(700), overtimeRatePerHour = Money.rupees(100), trade = "Putty mistri"))
        val pf = house(emptyList(), emptyList()).first; val rates = mapOf(4L to RateHistoryEntity(workerId = 4, dailyRatePaise = 65_000, effectiveFromEpochDay = start, createdAt = 0)); val r = WageReport(pf, listOf(hour, more), people, DateRange.ALL, rates)
        val s = r.ofOne(people[1]); assertEquals("₹700 per day, ₹90 per hour", s.value("Wage rate")); assertEquals("1 day, 6 h", s.value("Days worked")); assertEquals("₹1,440", s.value("Remaining to pay")); assertEquals(listOf(listOf("01/12/2026", "6 h", "₹90/h", "₹540", "", "₹540"), listOf("02/12/2026", "Full day + 2 h overtime at ₹100", "₹700", "₹900", "", "₹1,440")), s.table("Account A").rows)
        assertEquals("₹650 per day", r.ofOne(people[3]).value("Wage rate")); assertEquals(null, r.ofOne(people[0]).summary().firstOrNull { it.first == "Wage rate" })
    }

    /** Any house, any period: the document adds up, and agrees with what pages 293 and 295 calculate. */
    @Test fun theDocument_alwaysAgreesWithTheApp() = repeat(250) { seed ->
        val x = Random(seed); val days = List(x.nextInt(0, 40)) { day(it + 1L, x.nextLong(1, 4), x.nextLong(1, 4), x.nextInt(0, 25), x.nextLong(3, 12) * 100, listOf("0", "0.5", "1", "1.25").random(x)) }
        val pays = List(x.nextInt(0, 16)) { pay(it + 1L, listOf(1L, 2L, 3L, null).random(x), listOf(1L, 2L, 3L, null).random(x), x.nextInt(0, 28), x.nextLong(1, 40) * 50, listOf(PaymentType.PAYMENT, PaymentType.PAYMENT, PaymentType.ADVANCE, PaymentType.REFUND).random(x), deleted = x.nextInt(8) == 0) }
        val h = house(days, pays); val money = FinanceRepository.workerPayments(h.first); val byDay = setOf(1L, 2L)
        val app = people.associateWith { w -> WorkforceMath.position(w.id, h.second, money).accounts.filter { it.accountId in byDay } }
        val all = report(h).ofAll(true); assertEquals("ledger $seed", app.values.flatten().sumOfMoney { it.due }, money(all.value("Remaining to pay"))); val each = all.table("What remains")
        assertEquals(money(all.value("Remaining to pay")), each.rows.sumOfMoney { money(it.last()) }); assertEquals(app.values.flatten().sumOfMoney { it.earned }, money(each.totals!![4])); assertEquals(app.values.flatten().sumOfMoney { it.paid }, money(each.totals!![5])); assertEquals(app.values.flatten().sumOfMoney { it.paidOver }, money(each.totals!![6]))
        for ((w, there) in app) { val one = report(h).ofOne(w); assertEquals(there.sumOfMoney { it.due }, money(one.value("Remaining to pay"))); assertEquals(there.sumOfMoney { it.paid }, money(one.value("Paid"))); assertEquals(there.sumOfMoney { it.earned }, money(one.value("Wages earned")))
            // The days in between, cut anywhere, fit together: what remained at the end of one part is what the next begins with.
            val cut = x.nextInt(0, 28); val first = report(h, null, cut).ofOne(w); val rest = report(h, cut + 1).ofOne(w); val date = IndianFormat.date(start + cut + 1)
            assertEquals("seed $seed, ${w.name}, cut at $cut", money(first.value("Remaining to pay")), money(rest.value("Remaining before $date"))); assertEquals(money(one.value("Remaining to pay")), money(rest.value("Remaining to pay"))); assertEquals(money(one.value("Paid")), money(first.value("Paid")) + money(rest.value("Paid"))); assertEquals(money(one.value("Wages earned")), money(first.value("Wages earned")) + money(rest.value("Wages earned")))
            for (s in listOf(one, first, rest)) { s.table("Payments").let { t -> assertEquals(money(t.totals!![4]), t.rows.sumOfMoney { money(it[4]) }) }; s.filterIsInstance<ReportSection.Table>().forEach { t -> assertTrue(t.heading, (t.rows + listOfNotNull(t.totals)).all { it.size == t.columns.size } && t.widths?.size == t.columns.size) } } }
    }
}
