package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.SyncResult
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.PlanSnapshot
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.FundingReceiptEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.LoanEntity
import com.buildledger.core.database.entity.LoanPaymentEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.StageMaterialEntity
import com.buildledger.core.database.entity.StageMilestoneEntity
import com.buildledger.core.finance.plan.StageState
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.testing.FolderCloud
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Journey, budget, loan and cash flow on the Sharma project, through the real repositories and database. */
@RunWith(AndroidJUnit4::class)
class PlanWorkflowTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "plan-test")
    private val a by lazy { TestPhone(base, root, "a", stayOpen = true) }; private val b by lazy { TestPhone(base, root, "b", stayOpen = true) }
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { a.stop(); b.stop(); root.deleteRecursively() }
    private fun rs(n: Long) = Money.rupees(n)
    private suspend fun Running.now(p: Long): PlanSnapshot = plan.observe(p).first()
    private fun <T> Outcome<T>.ok(): T { assertTrue("$this", this is Outcome.Success); return (this as Outcome.Success).value }
    private fun Outcome<*>.refused(field: String) { assertTrue("$this", this is Outcome.Invalid && field in errors) }
    private val today = LocalDate.now().toEpochDay()

    @Test fun stagesAndBudget_divideTheTotal_andNeverChangeIt() = a.on {
        val p = seeder.seed(); val before = now(p); assertEquals(12, before.stages.size); assertEquals(rs(281_835), before.budget.recorded)
        assertEquals("Foundation, Plinth and others were there under their names", 25 - plan.addHouseStages(p), before.stages.count { s -> com.buildledger.core.finance.plan.HOUSE_STAGES.any { it.name.equals(s.name, true) } }); assertEquals(0, plan.addHouseStages(p))
        var s = now(p); assertEquals("Planning and design", s.stages.first().name); before.stages.forEach { o -> assertEquals(o.name, s.stage(o.id)!!.name) }
        fun PlanSnapshot.stage(n: String) = stages.first { it.name == n }
        fun PlanSnapshot.item(code: String) = items.first { it.name.startsWith("$code ·") }
        // Costs: account D is plaster; an expense of that work goes with it, one without a work stays out.
        plan.assign(p, s.item("D"), s.stage("Internal plaster").id); ledger.saveExpense(ExpenseEntity(projectId = p, workAccountId = s.item("D").id, category = ExpenseCategory.TOOLS, title = "Trowels", amountPaise = 500_00, paidPaise = 500_00, epochDay = today, createdAt = 0, updatedAt = 0)).ok()
        ledger.saveExpense(ExpenseEntity(projectId = p, category = ExpenseCategory.FOOD, title = "Tea", amountPaise = 100_00, paidPaise = 100_00, epochDay = today, createdAt = 0, updatedAt = 0)).ok(); s = now(p)
        assertEquals(rs(213_085), s.budget.stages.first { it.stage.name == "Internal plaster" }.cost); assertEquals(rs(282_435), s.budget.recorded); assertEquals("the parts are the whole", s.budget.recorded, s.budget.assigned + s.budget.unassigned)
        plan.assign(p, s.item("D"), s.stage("External plaster").id); s = now(p); assertEquals("moved, not counted twice", Money.ZERO, s.budget.stages.first { it.stage.name == "Internal plaster" }.cost); assertEquals(rs(213_085), s.budget.assigned)
        // Budget with reserve, a stage over its budget, one still to come.
        plan.setBudget(p, rs(-1), 0).refused("budget"); plan.setBudget(p, rs(300_000), 500).ok(); plan.saveStage(s.row(s.stage("External plaster").id)!!.copy(budgetPaise = 200_000_00, percent = 60)).ok(); plan.saveStage(s.row(s.stage("Painting").id)!!.copy(budgetPaise = 40_000_00)).ok(); s = now(p)
        assertEquals("69,350 without stage + 2,13,085 + 40,000", rs(322_435), s.budget.forecast); assertEquals(rs(7_435), s.budget.overLimit); assertTrue(s.budget.alerts().any { it.label == "External plaster" && it.over == rs(13_085) }); assertEquals(StageState.RUNNING, s.stage("External plaster").state); assertEquals("begins today when progress is entered", today, s.stage("External plaster").started)
        // Dates follow what waits for what; a circle is refused; the diary follows a new name.
        assertEquals(s.stages.count { !it.closed }, plan.planDates(p)); s = now(p); s.stages.forEach { x -> x.dependsOn.forEach { on -> assertTrue("${x.name} after ${s.stage(on)!!.name}", x.state == StageState.RUNNING || x.plannedStart!! > s.stage(on)!!.plannedEnd!!) } }
        plan.setWaits(p, s.stage("Excavation").id, s.stage("Handover").id, true).refused("waits")
        site.saveLog(SiteLogEntity(projectId = p, epochDay = today, workDone = "Primer", stage = "Painting", createdAt = 0, updatedAt = 0)).ok(); val paint = s.row(s.stage("Painting").id)!!; plan.saveStage(paint.copy(stage = "excavation")).refused("name"); plan.saveStage(paint.copy(stage = "Colour")).ok(); assertEquals("Colour", now(p).diary.single().stage)
        plan.saveStage(paint.copy(stage = "Colour", percent = 100, startedEpochDay = today, completedEpochDay = today - 3)).refused("completed")
        plan.saveMilestone(StageMilestoneEntity(stageId = paint.id, title = " ", createdAt = 0)).refused("title"); plan.saveMilestone(StageMilestoneEntity(stageId = paint.id, title = "First coat", dueEpochDay = today + 5, createdAt = 0)).ok(); plan.saveMaterial(StageMaterialEntity(stageId = paint.id, name = "Emulsion", quantity = "40.5".toBigDecimal(), unit = "l", createdAt = 0)).ok(); assertEquals(1, now(p).materials.size)
        plan.deleteStage(s.stage("External plaster").id); s = now(p); assertEquals("costs stay when a stage goes", rs(282_435), s.budget.unassigned); assertEquals(rs(25_085), s.finance.summary.grossDues); assertEquals(rs(7_050), s.finance.summary.unverifiedOverpayment)
    }

    @Test fun aLoan_isNeverACost_andTheCashFlowAddsUp() = a.on {
        val p = seeder.seed(); val loan = LoanEntity(sourceId = 0, sanctionedPaise = 1_000_000_00, annualRateBp = 900, months = 240, firstEmiEpochDay = LocalDate.now().plusDays(1).toEpochDay(), createdAt = 0, updatedAt = 0)
        fun src(k: FundingKind, n: String, v: Long) = FundingSourceEntity(projectId = p, kind = k, name = n, plannedPaise = v * 100, createdAt = 0, updatedAt = 0)
        plan.saveSource(src(FundingKind.LOAN, "Bank", 1_000_000), null).refused("planned"); plan.saveSource(src(FundingKind.LOAN, "Bank", 1_000_000), loan.copy(emiPaise = 7_000_00)).refused("emi"); val bank = plan.saveSource(src(FundingKind.LOAN, "Bank", 1_000_000), loan).ok(); val own = plan.saveSource(src(FundingKind.SAVINGS, "Savings", 200_000), null).ok()
        fun r(s: Long, v: Long, d: Long = today - 40) = FundingReceiptEntity(sourceId = s, amountPaise = v * 100, epochDay = d, createdAt = 0)
        val id = plan.addReceipt(r(bank, 600_000), "op1").ok(); assertEquals("the same tap twice", id, plan.addReceipt(r(bank, 600_000), "op1").ok()); assertTrue(plan.similarReceipt(r(bank, 600_000, today - 39))); plan.addReceipt(r(own, 200_000), "op2").ok(); plan.addReceipt(r(own, 1, today + 1), "op3").refused("date")
        var s = now(p); assertEquals(rs(800_000), s.received); assertEquals(rs(281_835), s.budget.recorded); assertEquals(rs(536_200), s.available); val acc = s.funding.first().account!!; assertEquals(rs(8_998), acc.emi); assertEquals(rs(4_500), acc.split(acc.emi, com.buildledger.core.finance.plan.LoanPaymentKind.EMI).first)
        fun pay(kind: String, v: Long, i: Long, q: Long) = LoanPaymentEntity(loanId = s.funding.first().loan!!.id, kind = kind, epochDay = today, amountPaise = v * 100, interestPaise = i * 100, principalPaise = q * 100, createdAt = 0)
        plan.addLoanPayment(pay("EMI", 8_998, 4_500, 4_000), acc.owed, "p0").refused("interest"); plan.addLoanPayment(pay("PREPAYMENT", 700_000, 0, 700_000), acc.owed, "p0").refused("amount"); plan.addLoanPayment(pay("EMI", 8_998, 4_500, 4_498), acc.owed, "p1").ok(); plan.addLoanPayment(pay("CHARGE", 500, 0, 0), acc.owed, "p2").ok(); s = now(p)
        assertEquals(rs(595_502), s.funding.first().account!!.owed); assertEquals(rs(526_702), s.available); assertEquals("costs and payments of the building as before", listOf(281_835, 263_800, 25_085, 7_050, 18_035).map { rs(it.toLong()) }, s.finance.summary.run { listOf(totalCost, totalPaid, grossDues, unverifiedOverpayment, netDifference) })
        val flow = s.cashFlow(LocalDate.now()); assertEquals("overdue dues now, undrawn loan and all instalments", s.available + rs(400_000) - rs(25_085) - s.funding.first().account!!.remaining()!!.fold(Money.ZERO) { x, y -> x + y.amount }, flow.last().after)
        plan.deleteSource(bank); s = now(p); assertEquals(rs(200_000), s.received); assertEquals("0", one("SELECT COUNT(*) FROM loan_payments")); assertEquals(rs(281_835), s.budget.recorded)
    }

    @Test fun thePlan_arrivesOnTheOtherPhone() {
        val cloud = FolderCloud(File(root, "account")); a.vault.create("correct horse".toCharArray()); b.vault.join(a.vault.load()!!)
        fun TestPhone.sync() = vault.let { v -> on { val r = sync.run(cloud, v); assertTrue("$r", r is SyncResult.Done); r as SyncResult.Done } }
        a.on { val p = seeder.seed(); plan.addHouseStages(p); val s = now(p); plan.assign(p, s.items.first { it.name.startsWith("D ·") }, s.stages.first { it.name == "Internal plaster" }.id); plan.planDates(p); val id = plan.saveSource(FundingSourceEntity(projectId = p, kind = FundingKind.LOAN, name = "Bank", plannedPaise = 100_00, createdAt = 0, updatedAt = 0), LoanEntity(sourceId = 0, sanctionedPaise = 100_00, annualRateBp = 900, months = 12, firstEmiEpochDay = 21_000, createdAt = 0, updatedAt = 0)).ok(); plan.addReceipt(FundingReceiptEntity(sourceId = id, amountPaise = 50_00, epochDay = 20_000, createdAt = 0), "x").ok() }
        b.on { repeat(3) { exec("DELETE FROM projects WHERE id = ${add("projects", "name" to "x$it", "status" to "IN_PROGRESS")}") } }; a.sync(); b.sync()
        b.on { val p = one("SELECT id FROM projects").toLong(); val s = now(p); assertEquals(25, s.stages.size.coerceAtMost(25)); val c = s.budget.stages.first { it.stage.name == "Internal plaster" }; assertEquals(rs(212_585), c.cost); assertTrue(c.stage.dependsOn.size == 2); assertEquals(Money(50_00), s.funding.single().account!!.owed); assertEquals(rs(281_835), s.budget.recorded)
            plan.saveStage(s.row(c.stage.id)!!.copy(percent = 80)).ok() }
        a.on { val s = now(1); plan.saveStage(s.row(s.stages.first { it.name == "Internal plaster" }.id)!!.copy(budgetPaise = 1_00)).ok() }; b.sync(); assertEquals("percent here, budget there: both kept", 0, a.sync().conflicts); b.sync(); listOf(a, b).forEach { x -> x.on { assertEquals("80|100", one("SELECT percent, budgetPaise FROM work_progress WHERE stage = 'Internal plaster'")) } }
        assertEquals(a.on { engine.contents().toSortedMap() }, b.on { engine.contents().toSortedMap() }); assertEquals(OwnerType.WORK_ACCOUNT.name, b.on { one("SELECT targetType FROM stage_links") })
    }
}
