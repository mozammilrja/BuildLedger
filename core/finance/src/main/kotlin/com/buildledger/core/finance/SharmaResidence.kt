package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import java.math.BigDecimal
import java.time.LocalDate

/**
 * The approved Sharma Residence reference data from the design handover (§5).
 * Used by automated tests and the optional "Load demo project" action. A fresh installation never loads it automatically.
 */
object SharmaResidence {
    const val PROJECT_NAME = "Sharma Residence"
    const val LOCATION = "Sector 14, Gurugram"
    val BUDGET = Money.rupees(450_000)

    private fun day(d: Int, m: Int = 12) = LocalDate.of(2026, m, d).toEpochDay()

    private fun labour(fraction: String, rate: Long, role: WorkerRole, worker: Long) =
        AttendanceLine(workerId = worker, role = role, fraction = BigDecimal(fraction), dailyRate = Money.rupees(rate))

    /** Account A — Labour + Mistri: 4.5 × ₹500 + 12.5 × ₹800 = ₹12,250; ₹19,300 recorded (two ₹8,650 entries). */
    val accountA = AccountInputs(
        accountId = 1, name = "Account A — Labour + Mistri", pricing = PricingMethod.DAILY_WAGE,
        attendance = listOf("1", "1", "1", "1", "0.5").map { labour(it, 500, WorkerRole.LABOUR, 1) } +
            (List(12) { "1" } + "0.5").map { labour(it, 800, WorkerRole.MISTRI, 2) },
        payments = listOf(
            PaymentLine(1, PaymentType.PAYMENT, Money.rupees(8_650), day(10)),
            PaymentLine(2, PaymentType.PAYMENT, Money.rupees(8_650), day(12)),
            PaymentLine(3, PaymentType.PAYMENT, Money.rupees(2_000), day(18)),
        ),
    )

    /** Account B — Daily labour: 10 × ₹700 = ₹7,000; paid ₹4,500. */
    val accountB = AccountInputs(
        accountId = 2, name = "Account B — Mistri work", pricing = PricingMethod.DAILY_WAGE,
        attendance = List(10) { labour("1", 700, WorkerRole.MISTRI, 3) },
        payments = listOf(PaymentLine(4, PaymentType.PAYMENT, Money.rupees(4_500), day(15))),
    )

    /** Account C — Fixed contract ₹50,000; paid ₹40,000. */
    val accountC = AccountInputs(
        accountId = 3, name = "Account C — Fixed contract", pricing = PricingMethod.FIXED,
        contractAmount = Money.rupees(50_000),
        payments = listOf(
            PaymentLine(5, PaymentType.PAYMENT, Money.rupees(25_000), day(5)),
            PaymentLine(6, PaymentType.PAYMENT, Money.rupees(15_000), day(16)),
        ),
    )

    /** Account D — Plastering: 26.5 × 53 × 2 = 2,809 sq ft × ₹65 = ₹1,82,585 + ₹30,000 extras; paid ₹2,00,000. */
    val accountD = AccountInputs(
        accountId = 4, name = "Account D — Plastering", pricing = PricingMethod.AREA,
        unitRate = Money.rupees(65),
        measuredQuantity = BigDecimal("26.5") * BigDecimal("53") * BigDecimal("2"),
        extras = listOf(ExtraLine("Front design plaster", Money.rupees(15_000)), ExtraLine("Stairs & rooms extra", Money.rupees(15_000))),
        payments = listOf(
            PaymentLine(7, PaymentType.PAYMENT, Money.rupees(100_000), day(1)),
            PaymentLine(8, PaymentType.PAYMENT, Money.rupees(100_000), day(20)),
        ),
    )

    val accounts = listOf(accountA, accountB, accountC, accountD)
}
