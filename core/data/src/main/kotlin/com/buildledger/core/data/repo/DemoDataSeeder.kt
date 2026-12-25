package com.buildledger.core.data.repo

import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.dao.ProjectDao
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.finance.SharmaResidence
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WorkerRole
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads the approved Sharma Residence reference project on request ("Load demo project" in settings, tests).
 * Everything goes through the normal repositories, so validation, audit history and discrepancy detection run as
 * for user data. A fresh install never calls this.
 */
/** Loads the demo project. Bound only in debug and verify builds (app/src/debug, app/src/verify); absent in release. */
interface DemoProjectLoader { suspend fun seed(): Long }

@Singleton
class DemoDataSeeder @Inject constructor(
    private val projects: ProjectRepository,
    private val projectDao: ProjectDao,
    private val workforce: WorkforceRepository,
    private val ledger: LedgerRepository,
    private val site: SiteRepository,
    private val time: TimeSource,
) : DemoProjectLoader {
    private fun <T> Outcome<T>.get(): T = when (this) {
        is Outcome.Success -> value
        is Outcome.Invalid -> error("Demo data invalid: $errors")
        is Outcome.Failure -> error(message)
    }

    override suspend fun seed(): Long {
        projects.ensureDefaultCategories()
        val today = time.today()
        // Work happened over the last few weeks, so every date is in the past.
        val base = today.minusDays(30).toEpochDay()
        val existing = projectDao.all().firstOrNull { it.name == SharmaResidence.PROJECT_NAME }
        if (existing != null) return existing.id
        val pid = projects.saveProject(ProjectEntity(
            name = SharmaResidence.PROJECT_NAME, location = SharmaResidence.LOCATION, clientName = "Mr. Sharma", projectType = "New house",
            startEpochDay = today.minusDays(90).toEpochDay(), budgetPaise = SharmaResidence.BUDGET.paise, floorsPlanned = 2,
            builtUpAreaSqFt = BigDecimal(2400), status = ProjectStatus.IN_PROGRESS, notes = "Ground + 1 residence (demo data)", createdAt = 0, updatedAt = 0,
        )).get()
        val cats = projectDao.observeCategories().first()
        fun cat(name: String) = cats.first { it.name == name }.id

        fun account(code: String, name: String, catName: String, pricing: PricingMethod, rate: Long = 0, amount: Long = 0, unit: String = "") = WorkAccountEntity(
            projectId = pid, categoryId = cat(catName), code = code, name = name, pricing = pricing, unitRatePaise = rate * 100,
            contractAmountPaise = amount * 100, unit = unit, scopeLabel = "Ground + First", createdAt = 0, updatedAt = 0,
        )
        val a = projects.saveAccount(account("A", "Labour + Mistri", "Labour & Mistri", PricingMethod.DAILY_WAGE)).get()
        val b = projects.saveAccount(account("B", "Mistri work", "Labour & Mistri", PricingMethod.DAILY_WAGE)).get()
        val c = projects.saveAccount(account("C", "Fixed contract", "Electrical", PricingMethod.FIXED, amount = 50_000)).get()
        val d = projects.saveAccount(account("D", "Plastering", "Plastering", PricingMethod.AREA, rate = 65, unit = "sq ft").copy(progressPercent = 100)).get()

        suspend fun worker(name: String, role: WorkerRole, rate: Long) = workforce.saveWorker(
            WorkerEntity(name = name, phone = "", role = role, createdAt = 0, updatedAt = 0),
            RateHistoryEntity(workerId = 0, dailyRatePaise = rate * 100, overtimeRatePerHourPaise = rate * 100 / 8, effectiveFromEpochDay = base - 60, createdAt = 0),
        ).get()
        val ramesh = worker("Ramesh Mistri", WorkerRole.MISTRI, 800)
        val suresh = worker("Suresh Labour", WorkerRole.LABOUR, 500)
        val ganesh = worker("Ganesh Mistri", WorkerRole.MISTRI, 700)

        // Account A: Suresh 4.5 days (4 full + 1 half) at ₹500; Ramesh 12.5 days (12 full + 1 half) at ₹800.
        val drafts = buildList {
            repeat(4) { add(AttendanceDraft(suresh, a, base + it, AttendanceStatus.PRESENT)) }
            add(AttendanceDraft(suresh, a, base + 4, AttendanceStatus.HALF_DAY))
            repeat(12) { add(AttendanceDraft(ramesh, a, base + it, AttendanceStatus.PRESENT)) }
            add(AttendanceDraft(ramesh, a, base + 12, AttendanceStatus.HALF_DAY))
            // Account B: Ganesh 10 days at ₹700.
            repeat(10) { add(AttendanceDraft(ganesh, b, base + 13 + it, AttendanceStatus.PRESENT)) }
        }
        workforce.markAll(pid, drafts).get()

        // Account C: fixed contract of ₹50,000 (attendance, if any, is covered by the contract).
        ledger.saveContract(ContractEntity(projectId = pid, workAccountId = c, title = "Electrical wiring — full house", type = ContractType.FIXED,
            amountPaise = 5_000_000, startEpochDay = base, scope = "Concealed wiring, DB and points for G+1", createdAt = 0, updatedAt = 0)).get()

        // Account D: 26.5 × 53 × 2 = 2,809 sq ft at ₹65 + ₹30,000 extras.
        site.saveMeasurement(
            MeasurementEntity(projectId = pid, workAccountId = d, title = "Plaster area — Ground + First", unit = "sq ft", epochDay = base + 20, verified = true, createdAt = 0, updatedAt = 0),
            listOf(MeasurementSectionEntity(measurementId = 0, label = "Walls (both floors)", length = BigDecimal("26.5"), breadth = BigDecimal("53"), count = BigDecimal("2"))),
        ).get()
        ledger.saveExtra(AdditionalWorkEntity(workAccountId = d, title = "Front design plaster", amountPaise = 1_500_000, epochDay = base + 22, createdAt = 0), pid).get()
        ledger.saveExtra(AdditionalWorkEntity(workAccountId = d, title = "Stairs & rooms extra", amountPaise = 1_500_000, epochDay = base + 23, createdAt = 0), pid).get()

        // Payments to individual workers carry their workerId, so worker screens can attribute them (account totals are unaffected).
        suspend fun pay(account: Long, rupees: Long, day: Long, mode: PaymentMode, payee: String, verified: Boolean = true, ref: String = "", worker: Long? = null) =
            ledger.savePayment(PaymentEntity(projectId = pid, workAccountId = account, workerId = worker, type = PaymentType.PAYMENT, amountPaise = rupees * 100, epochDay = day,
                mode = mode, payeeName = payee, reference = ref, verification = if (verified) VerificationStatus.VERIFIED else VerificationStatus.UNVERIFIED,
                createdAt = 0, updatedAt = 0)).get()
        // Account A: ₹19,300 recorded, including two ₹8,650 entries (one is likely a duplicate).
        pay(a, 8_650, base + 14, PaymentMode.CASH, "Ramesh Mistri", worker = ramesh)
        pay(a, 8_650, base + 15, PaymentMode.CASH, "Ramesh Mistri", verified = false, worker = ramesh)
        pay(a, 2_000, base + 18, PaymentMode.UPI, "Suresh Labour", ref = "UPI 4417", worker = suresh)
        pay(b, 4_500, base + 24, PaymentMode.UPI, "Ganesh Mistri", ref = "UPI 5520", worker = ganesh)
        pay(c, 25_000, base + 5, PaymentMode.BANK_TRANSFER, "Electrical contractor", ref = "NEFT 0091")
        pay(c, 15_000, base + 19, PaymentMode.BANK_TRANSFER, "Electrical contractor", ref = "NEFT 0133")
        pay(d, 1_00_000, base + 10, PaymentMode.BANK_TRANSFER, "Plaster contractor", ref = "NEFT 0102")
        pay(d, 1_00_000, base + 26, PaymentMode.BANK_TRANSFER, "Plaster contractor", ref = "NEFT 0158")

        site.ensureStages(pid)
        projects.setActive(pid)
        return pid
    }
}
