package com.buildledger.feature.workforce

import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.WorkerAccountPosition
import com.buildledger.core.finance.WorkerPosition
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class WorkforceLogicTest {
    private val rate = RateHistoryEntity(workerId = 1, dailyRatePaise = 80_000, hourlyRatePaise = 0, overtimeRatePerHourPaise = 10_000, effectiveFromEpochDay = 0, createdAt = 0)

    @Test fun shift_fullDayWithOvertime_usesCapturedRates() {
        val f = ShiftForm(AttendanceStatus.PRESENT, overtime = "2")
        assertTrue(f.errors(rate).isEmpty())
        assertEquals(Money.rupees(1_000), FinancialEngine.wage(f.line(1, null, rate, coveredByContract = false)!!))
        val d = f.draft(1, 7, 100)
        assertEquals(BigDecimal("1.0"), d.fraction); assertEquals(BigDecimal("2"), d.overtimeHours); assertEquals(7L, d.workAccountId)
    }

    @Test fun shift_customFraction_andAbsentIgnoresOvertime() {
        val custom = ShiftForm(AttendanceStatus.CUSTOM, fraction = "0.75")
        assertEquals(Money.rupees(600), FinancialEngine.wage(custom.line(1, null, rate, false)!!))
        assertEquals(mapOf("fraction" to "Enter the day fraction, e.g. 0.75").keys, ShiftForm(AttendanceStatus.CUSTOM, fraction = "abc").errors(rate).keys)
        val absent = ShiftForm(AttendanceStatus.ABSENT, overtime = "3")
        assertEquals(BigDecimal.ZERO, absent.draft(1, 1, 1).overtimeHours)
        assertEquals(Money.ZERO, FinancialEngine.wage(absent.line(1, null, rate, false)!!))
    }

    @Test fun shift_hourlyNeedsAnHourlyRate_andCoverageMarksLine() {
        assertTrue("hours" in ShiftForm(AttendanceStatus.HOURLY, hours = "6").errors(rate))
        assertTrue("rate" in ShiftForm().errors(null))
        val hourly = rate.copy(hourlyRatePaise = 12_000)
        assertTrue(ShiftForm(AttendanceStatus.HOURLY, hours = "6").errors(hourly).isEmpty())
        assertEquals(Money.rupees(720), FinancialEngine.wage(ShiftForm(AttendanceStatus.HOURLY, hours = "6").line(1, null, hourly, false)!!))
        assertTrue(ShiftForm(covered = false).line(1, null, rate, coveredByContract = true)!!.includedInContract)
        assertTrue(ShiftForm(covered = true).draft(1, 1, 1).includedInContract)
    }

    @Test fun balanceFilter_usesPerAccountFigures() {
        val p = WorkerPosition(1, listOf(
            WorkerAccountPosition(1, BigDecimal.ONE, BigDecimal.ZERO, Money.rupees(800), Money.rupees(1_000)),
            WorkerAccountPosition(2, BigDecimal.ONE, BigDecimal.ZERO, Money.rupees(700), Money.ZERO),
        ))
        assertTrue(p.matches(BalanceFilter.DUE))
        assertTrue(p.matches(BalanceFilter.OVERPAID))
        assertFalse(p.matches(BalanceFilter.SETTLED))
        assertTrue(WorkerPosition(2, emptyList()).matches(BalanceFilter.SETTLED))
    }
}
